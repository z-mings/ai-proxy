package com.example.server.handler;

import com.example.client.ChannelPoolManager;
import com.example.constants.ChannelAttributes;
import com.example.pojo.ResolvedRoute;
import com.example.pojo.Usage;
import com.example.pojo.entity.AuditEvent;
import com.example.server.AuditWriterService;
import com.example.server.QuotaCounter;
import com.example.server.UsageSniffer;
import com.example.utils.AuditEventBuilder;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.*;
import io.netty.channel.pool.FixedChannelPool;
import io.netty.handler.codec.http.*;
import io.netty.util.concurrent.ScheduledFuture;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * 上游响应处理器 — 接收上游响应并写回客户端
 * <p>
 * 职责：
 * 1. 将上游 HttpResponse / HttpContent 透传写回客户端
 * 2. SSE 流式：逐 chunk 透传，集成 UsageSniffer 提取 usage
 * 3. 非流式：直接透传（HttpResponseEncoder 自动聚合）
 * 4. TTFB / 空闲超时控制
 * 5. HTTP 响应完成（LastHttpContent）时存活归还连接池，支持 keepalive 复用
 * 6. 上游异常断连时（channelInactive）兜底归还，pool 自动 discard 并补充
 *
 * @author 19146
 * @since 2026/6/21 22:55
 */
@Slf4j
@RequiredArgsConstructor
public class UpResponseHandler extends ChannelInboundHandlerAdapter {


    private final ResolvedRoute route;
    private final Channel clientChannel;
    private final ChannelPoolManager poolManager;
    private final Channel upstreamChannel;
    private final UsageSniffer usageSniffer;
    private final String requestId;
    private final AuditWriterService auditWriterService;
    private final QuotaCounter quotaCounter;

    private ScheduledFuture<?> ttfbTimeoutFuture;

    /**
     * 是否已完成审计和配额修正（防止 channelInactive 重复触发）
     */
    private volatile boolean finalized;

    /**
     * 是否已归还连接池（防止 LastHttpContent 和 channelInactive 重复释放）
     */
    private volatile boolean released;

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
        if (msg instanceof HttpResponse response) {
            handleResponseHeaders(response);
        } else if (msg instanceof HttpContent content) {
            handleContent(content);
        }
    }

    @Override
    public void channelInactive(ChannelHandlerContext ctx) {
        // 1. 审计 + 配额修正（幂等：已在 LastHttpContent 时完成则跳过）
        finalizeResponseIfNeeded();
        // 2. 关闭客户端连接
        if (clientChannel.isActive()) {
            clientChannel.close();
        }
        // 3. 兜底归还：响应完成前异常断连，此时 channel 已死
        //    FixedChannelPool 检测到 inactive 后自动 discard 并补充新连接
        if (!released) {
            releaseToPool();
        }
        cancelTimeouts();
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
        log.error("上游响应处理异常 — requestId: {}", requestId, cause);
        if (clientChannel.isActive()) {
            clientChannel.close();
        }
        ctx.close();
    }

    /**
     * 处理上游响应头 — 判断流式/非流式，写回客户端，存储元数据用于审计。
     * <p>
     * 关键：无论流式还是非流式，都必须先写回 HttpResponse 头，
     * 否则客户端管道的 HttpResponseEncoder 缺少状态行，后续 body chunk 无法正确编码。
     */
    private void handleResponseHeaders(HttpResponse response) {
        if (ttfbTimeoutFuture != null) {
            ttfbTimeoutFuture.cancel(false);
        }
        String contentType = response.headers().get(HttpHeaderNames.CONTENT_TYPE);
        boolean isStreaming = contentType != null && contentType.contains(HttpHeaderValues.TEXT_EVENT_STREAM);
        clientChannel.attr(ChannelAttributes.STREAM).set(isStreaming);

        // 存储响应元数据用于审计
        clientChannel.attr(ChannelAttributes.RESPONSE_STATUS).set(response.status().code());
        clientChannel.attr(ChannelAttributes.RESPONSE_CONTENT_TYPE).set(contentType);
        clientChannel.attr(ChannelAttributes.RESPONSE_HEADERS).set(response.headers().toString());
        // 初始化响应体累积缓冲区
        clientChannel.attr(ChannelAttributes.RESPONSE_BODY).set(new byte[0]);
        clientChannel.writeAndFlush(response)
                .addListener(f -> {
                    if (!f.isSuccess()) {
                        log.warn("写回响应头失败 — requestId: {}", requestId, f.cause());
                    }
                });
    }


    /**
     * 处理响应体 chunk — 透传到客户端，流式时提取 usage，累积审计响应体
     * <p>
     * 关键：在收到 LastHttpContent（HTTP 响应体接收完毕的信号）时立即触发审计，
     * 而非等待 channelInactive。因为 HTTP/1.1 keepalive 下响应完成后连接可能
     * 闲置很久才关闭，导致 latencyMs = 实际延迟 + 空闲等待 ≈ 虚高。
     * <p>
     * 此规则对流式（SSE）同样适用：LastHttpContent 标志着所有 SSE 事件
     * 已接收完毕（含结尾的 usage 数据），此时触发审计延迟准确。
     */
    private void handleContent(HttpContent content) {
        try {
            clientChannel.writeAndFlush(content.retain()).addListener(
                    (ChannelFutureListener) future -> {
                        if (!future.isSuccess()) {
                            log.warn("写回客户端失败（客户端可能已断开） — requestId: {}, {}",
                                    requestId, future.cause() != null ? future.cause().getMessage() : "unknown");
                        }
                    });
            Boolean isStream = clientChannel.attr(ChannelAttributes.STREAM).get();
            if (Boolean.TRUE.equals(isStream) && content.content().isReadable()) {
                usageSniffer.feed(content.content());
            }
            // 累积响应体用于审计
            accumulateResponseBody(content.content());
            // HTTP 响应体接收完毕 → 审计 + 存活归还（此时延迟计算准确）
            // 不论流式还是非流式，LastHttpContent 都是 HTTP 消息结束的标志
            if (content instanceof LastHttpContent) {
                finalizeResponseIfNeeded();
                releaseToPool();
            }
        } finally {
            content.release();
        }
    }

    /**
     * 累积响应体字节用于审计
     */
    private void accumulateResponseBody(ByteBuf buf) {
        if (!buf.isReadable()) {
            return;
        }
        int chunkLen = buf.readableBytes();
        byte[] existing = clientChannel.attr(ChannelAttributes.RESPONSE_BODY).get();
        if (existing == null) {
            existing = new byte[0];
        }
        int existingLen = existing.length;
        byte[] newBody = new byte[existingLen + chunkLen];
        System.arraycopy(existing, 0, newBody, 0, existingLen);
        buf.getBytes(buf.readerIndex(), newBody, existingLen, chunkLen);
        clientChannel.attr(ChannelAttributes.RESPONSE_BODY).set(newBody);
    }


    /**
     * 终态化审计 + 配额修正。
     * <p>
     * 保证最多执行一次（通过 finalized 标志）：
     * - 主路径：由 handleContent() 在 LastHttpContent（HTTP 响应体接收完毕）时触发，
     * 此时 latencyMs = System.currentTimeMillis() - START_TIME 计算准确
     * - 兜底路径：由 channelInactive() 触发（连接意外关闭等场景）
     * - 无论哪种路径先到，后续调用为 no-op，不会重复构建审计事件
     */
    private void finalizeResponseIfNeeded() {
        if (finalized) {
            return;
        }
        finalized = true;
        // 1. 存储最终 usage 到 Channel attr（供 audit 和配额修正读取）
        Usage finalUsage = usageSniffer.getUsage();
        if (finalUsage != null && finalUsage.hasData()) {
            clientChannel.attr(ChannelAttributes.USAGE).set(finalUsage);
        }
        // 2. 配额修正：根据真实 usage 多退少补（在 vThread 中异步执行）
        quotaCounter.reconcile(clientChannel, null, false);
        // 3. 构建审计事件并入队（fire-and-forget，不阻塞 Netty 线程）
        try {
            AuditEvent auditEvent = AuditEventBuilder.build(
                    clientChannel,
                    null,   // FullHttpRequest 不再可用于此回调
                    null,   // 流式场景无 FullHttpResponse，状态码从 Channel attr 读取
                    null    // 正常完成，无错误
            );
            auditWriterService.audit(auditEvent);
        } catch (Exception e) {
            log.warn("审计事件构建失败 — requestId: {}", requestId, e);
        }
    }

    /**
     * 归还上游连接到池（幂等）。
     * <p>
     * 主路径：handleContent() 收到 LastHttpContent 后调用，此时 channel 仍 active，
     * FixedChannelPool 触发 channelReleased → 清理管道 → 入池复用。
     * <p>
     * 兜底路径：channelInactive() 调用（上游异常断连），channel 已死，
     * FixedChannelPool 检测到 inactive → discard 并补充新连接。
     * <p>
     * 双重检查锁防止 LastHttpContent 和 channelInactive 并发（上游在
     * 发送 LastHttpContent 后立即 FIN 的场景）。
     */
    private void releaseToPool() {
        if (released) {
            return;
        }
        released = true;

        // 1. 从管道移除自身（channelReleased 的兜底清理也会做）
        try {
            upstreamChannel.pipeline().remove(this);
        } catch (Exception e) {
            // 管道已关闭或 handler 已被移除
            log.error("releaseToPool error", e);
        }

        // 2. 归还到连接池
        FixedChannelPool pool = poolManager.getOrCreate(route.hostPort(), null);
        if (pool != null) {
            pool.release(upstreamChannel);
        }

        cancelTimeouts();
    }

    public void startTtfbTimeout(EventLoop eventLoop, long timeoutMs) {
        ttfbTimeoutFuture = eventLoop.schedule(() -> {
            log.warn("TTFB 超时 — requestId: {}, timeout: {}ms", requestId, timeoutMs);
            if (clientChannel.isActive()) {
                writeErrorAndClose();
            }
            upstreamChannel.close();
        }, timeoutMs, TimeUnit.MILLISECONDS);
    }

    private void writeErrorAndClose() {
        String errorJson = String.format(
                "{\"error\":{\"type\":\"server_error\",\"code\":\"%s\",\"message\":\"上游服务链接超时\",\"request_id\":\"%s\"}}",
                "upstream_unreachable", requestId);
        byte[] bytes = errorJson.getBytes(StandardCharsets.UTF_8);
        DefaultFullHttpResponse errorResponse = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.BAD_GATEWAY, Unpooled.wrappedBuffer(bytes));
        errorResponse.headers()
                .set(HttpHeaderNames.CONTENT_TYPE, HttpHeaderValues.APPLICATION_JSON)
                .set(HttpHeaderNames.CONTENT_LENGTH, bytes.length);
        clientChannel.writeAndFlush(errorResponse).addListener(ChannelFutureListener.CLOSE);
    }

    private void cancelTimeouts() {
        if (ttfbTimeoutFuture != null) {
            ttfbTimeoutFuture.cancel(false);
        }
    }
}