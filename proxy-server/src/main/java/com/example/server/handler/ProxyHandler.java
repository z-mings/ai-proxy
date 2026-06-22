package com.example.server.handler;

import com.example.client.ChannelPoolManager;
import com.example.client.UpstreamClient;
import com.example.constants.ChannelAttributes;
import com.example.constants.ProxyErrorCode;
import com.example.exception.ErrorResponse;
import com.example.pojo.ResolvedRoute;
import com.example.pojo.entity.AuditEvent;
import com.example.pojo.enums.ApiFormat;
import com.example.server.AuditWriterService;
import com.example.server.QuotaCounter;
import com.example.server.UsageSniffer;
import com.example.utils.AuditEventBuilder;
import com.example.utils.HeaderUtils;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.handler.codec.http.*;
import io.netty.handler.ssl.SslContext;
import io.netty.handler.ssl.SslContextBuilder;
import io.netty.handler.ssl.SslHandler;
import io.netty.handler.ssl.util.InsecureTrustManagerFactory;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import javax.net.ssl.SSLException;
import java.util.function.Consumer;

import static com.example.constants.PathPrefix.ANTHROPIC;
import static com.example.constants.PathPrefix.OPENAI;


/**
 * 代理转发 Handler — 将请求转发到上游厂商
 * <p>
 * 职责：
 * 1. 准备上游请求头（替换鉴权、剥离 hop-by-hop、设置 Host/Content-Length）
 * 2. 确保上游管线正确装配（HttpClientCodec + SslHandler + ResponseHandler）
 * 3. 等待 TLS 握手完成后写出请求
 * 4. 上游 4xx/5xx 原样透传（不重写错误体）
 *
 * @author 19146
 * @since 2026/6/21 16:27
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ChannelHandler.Sharable
public class ProxyHandler extends ChannelInboundHandlerAdapter {

    private final AuditWriterService auditWriterService;
    private final ChannelPoolManager channelPoolManager;
    private final UpstreamClient upstreamClient;
    private final QuotaCounter quotaCounter;

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
        if (!(msg instanceof FullHttpRequest request)) {
            super.channelRead(ctx, msg);
            return;
        }
        Channel clientChannel = ctx.channel();
        String requestId = clientChannel.attr(ChannelAttributes.REQUEST_ID).get();
        // 1. 获取路由信息
        ResolvedRoute route = clientChannel.attr(ChannelAttributes.ROUTE).get();
        if (route == null) {
            ctx.fireChannelRead(msg);
            return;
        }
        // 2. 准备上游请求头
        prepareUpstreamHeaders(request, route);
        log.debug("转发请求到上游 — requestId: {}, upstream: {}{}", requestId, route.baseUrl(), request.uri());
        // 3. 创建 UsageSniffer 和完成回调
        ApiFormat format = clientChannel.attr(ChannelAttributes.API_FORMAT).get();
        UsageSniffer sniffer = new UsageSniffer(format);
        Consumer<Throwable> onComplete = buildCompleteHandler(ctx, clientChannel, requestId);
        // 4. 异步转发
        upstreamClient.forward(route, null)
                .thenAccept(upChannel -> forwardToUpstream(upChannel, request, route, clientChannel, sniffer, requestId, onComplete))
                .exceptionally(e -> {
                    onComplete.accept(e);
                    return null;
                });
    }

    /**
     * 准备转发到上游的请求头：替换鉴权、剥离 hop-by-hop、补回必需的端到端头
     */
    private void prepareUpstreamHeaders(FullHttpRequest request, ResolvedRoute route) {
        HttpHeaders headers = request.headers();
        HeaderUtils.replaceAuthHeader(headers, route.authHeaderStyle(), route.upstreamApiKey());
        HeaderUtils.removeHopByHop(headers);
        // 以下头部被 hop-by-hop 清理移除，必须重新设置
        headers.set(HttpHeaderNames.HOST, route.upstreamHost());
        headers.set(HttpHeaderNames.CONTENT_LENGTH, request.content().readableBytes());
        String uri = request.uri();
        if (uri.startsWith(OPENAI)){
            uri = uri.substring(7);
        } else if (uri.startsWith(ANTHROPIC)){
            uri =  uri.substring(10);
        }
        if (route.pathPrefix()!=null && !route.pathPrefix().isBlank()){
            uri = route.pathPrefix() + uri;
        }
        request.setUri(uri);
    }

    private Consumer<Throwable> buildCompleteHandler(ChannelHandlerContext ctx,
                                                     Channel clientChannel,
                                                     String requestId) {
        return error -> {
            if (error != null) {
                log.warn("上游转发异常 — requestId: {}, error: {}", requestId, error.getMessage());
                // 错误场景：退还预扣配额
                quotaCounter.reconcile(clientChannel, error, false);

                // 错误场景：审计事件（上游不可达，无响应数据）
                try {
                    AuditEvent errorAudit = AuditEventBuilder.build(
                            clientChannel,
                            null,   // FullHttpRequest 不可用于回调
                            null,   // 无上游响应
                            error.getMessage()
                    );
                    auditWriterService.audit(errorAudit);
                } catch (Exception auditEx) {
                    log.warn("审计事件构建失败（错误场景） — requestId: {}", requestId, auditEx);
                }
                if (clientChannel.isActive()) {
                    ErrorResponse.of(ProxyErrorCode.UPSTREAM_UNREACHABLE, requestId).writeTo(ctx, HttpResponseStatus.BAD_GATEWAY);
                }
            } else {
                log.debug("上游转发完成 — requestId: {}", requestId);
            }
        };
    }

    /**
     * 装配上游管线并写出请求。
     * 管线顺序（Head → Tail）：ssl → http-codec → responseHandler
     * <p>
     * 注意：不使用 IdleStateHandler，因为 LLM SSE 流式响应可能有长间隙，
     * 且 IdleStateHandler 不会关闭 Channel，但会诱导中间网关在 60s 空闲后
     * 主动切断连接，导致客户端收到 "Connection closed mid-response"。
     * 上游超时由 TTFB timeout（30s）覆盖。
     */
    public void forwardToUpstream(Channel upstreamChannel, FullHttpRequest request, ResolvedRoute route, Channel clientChannel,
                                  UsageSniffer sniffer, String requestId, Consumer<Throwable> onComplete) {
        // 装配响应处理器（传入 AuditWriter + QuotaHandler 用于响应完成时审计和配额修正）
        UpResponseHandler responseHandler = new UpResponseHandler(route, clientChannel, channelPoolManager,
                upstreamChannel, sniffer, requestId, auditWriterService, quotaCounter);
        // 确保 HttpClientCodec 存在（initChannel 可能未正确添加）
        ensureHttpCodec(upstreamChannel);
        upstreamChannel.pipeline().addLast(responseHandler);
        responseHandler.startTtfbTimeout(upstreamChannel.eventLoop(), 30000);
        // 确保 TLS 就绪，然后写出
        writeWithTlsHandshake(upstreamChannel, request, route, requestId, onComplete);
    }

    /**
     * 确保上游管线中存在 HttpClientCodec
     */
    private void ensureHttpCodec(Channel upstreamChannel) {
        if (upstreamChannel.pipeline().get("http-codec") != null) {
            return;
        }
        if (upstreamChannel.pipeline().get("ssl") != null) {
            upstreamChannel.pipeline().addAfter("ssl", "http-codec", new HttpClientCodec());
        } else {
            upstreamChannel.pipeline().addFirst("http-codec", new HttpClientCodec());
        }
    }


    /**
     * 确保 TLS 处理器存在并等待握手完成，然后写出请求。
     * <p>
     * SslHandler 在 ChannelInitializer 中可能因闭包捕获问题未被添加，
     * 此处提供兜底：若 route.tls() 为 true 但管线中无 SslHandler，则就地创建。
     */
    private void writeWithTlsHandshake(Channel upstreamChannel, FullHttpRequest request,
                                       ResolvedRoute route, String requestId,
                                       Consumer<Throwable> onComplete) {
        SslHandler sslHandler = upstreamChannel.pipeline().get(SslHandler.class);

        if (route.tls() && sslHandler == null) {
            try {
                SslContext sslCtx = SslContextBuilder.forClient()
                        .trustManager(InsecureTrustManagerFactory.INSTANCE)
                        .build();
                sslHandler = sslCtx.newHandler(
                        upstreamChannel.alloc(), route.upstreamHost(), route.upstreamPort());
                upstreamChannel.pipeline().addFirst("ssl", sslHandler);
                log.debug("TLS 兜底装配 — requestId: {}", requestId);
            } catch (SSLException e) {
                log.error("TLS 配置失败 — requestId: {}", requestId, e);
                onComplete.accept(e);
                return;
            }
        }
        if (sslHandler != null) {
            sslHandler.handshakeFuture().addListener(handshakeFuture -> {
                if (handshakeFuture.isSuccess()) {
                    writeRequest(upstreamChannel, request, requestId, onComplete);
                } else {
                    log.warn("TLS 握手失败 — requestId: {}", requestId, handshakeFuture.cause());
                    onComplete.accept(handshakeFuture.cause());
                }
            });
        } else {
            writeRequest(upstreamChannel, request, requestId, onComplete);
        }
    }

    private void writeRequest(Channel upstreamChannel, FullHttpRequest request,
                              String requestId, Consumer<Throwable> onComplete) {
        upstreamChannel.writeAndFlush(request).addListener(writeFuture -> {
            if (!writeFuture.isSuccess()) {
                log.warn("写出到上游失败 — requestId: {}", requestId, writeFuture.cause());
                onComplete.accept(writeFuture.cause());
            }
        });
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
        String requestId = ctx.channel().attr(ChannelAttributes.REQUEST_ID).get();

        // Connection reset / Broken pipe 是客户端在收到响应后主动断连，
        // 属于正常 TCP 行为，降级为 DEBUG 日志避免告警噪音
        if (isClientDisconnect(cause)) {
            log.debug("客户端连接断开 — requestId: {}, reason: {}",
                    requestId, cause.getMessage());
        } else {
            log.error("ProxyHandler 异常 — requestId: {}", requestId, cause);
        }
        ctx.close();
    }

    /**
     * 判断是否为客户端正常断连（非错误）
     * <p>
     * 常见场景：客户端收到完整响应后关闭连接（HTTP keep-alive 期间），
     * 或响应已写回但客户端主动 RST。这些不需要告警。
     */
    private boolean isClientDisconnect(Throwable cause) {
        if (cause == null) {
            return false;
        }
        String msg = cause.getMessage();
        if (msg == null) {
            return false;
        }
        return msg.contains("Connection reset") || msg.contains("Broken pipe")
                || msg.contains("connection reset");
    }
}