package com.example.server.handler;

import com.example.constants.ChannelAttributes;
import com.example.constants.ProxyErrorCode;
import com.example.exception.ErrorResponse;
import com.example.pojo.enums.ApiFormat;
import com.example.utils.IdUtil;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.HttpMethod;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import static com.example.constants.PathPrefix.ANTHROPIC;
import static com.example.constants.PathPrefix.OPENAI;

/**
 * 入站路由 Handler — 管线第一个业务 Handler
 * <p>
 * 职责：
 * 1. 根据请求路径判定 API 格式（/chat → OPENAI, /anthropic → ANTHROPIC）
 * 2. 生成请求唯一 ID（UUID v4），绑定到 Channel
 * 3. 记录请求开始时间（epoch ms），用于延迟计算
 * 4. 未知路径返回 404 path_not_found
 * <p>
 * 注：此 handler 为 @Sharable 单例，在 Netty EventLoop 线程执行，无阻塞操作。
 *
 * @author 19146
 * @since 2026/6/20 21:52
 */
@Slf4j
@Component
@ChannelHandler.Sharable
public class InboundRouterHandler extends ChannelInboundHandlerAdapter {

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
        if (!(msg instanceof FullHttpRequest request)) {
            // 非 FullHttpRequest 透传（Aggregator 已保证）
            super.channelRead(ctx, msg);
            return;
        }
        // 1. 路径解析 → API 格式
        String path = request.uri();
        ApiFormat format;
        if (path.startsWith(OPENAI)) {
            format = ApiFormat.OPENAI;
        } else if (path.startsWith(ANTHROPIC)) {
            format = ApiFormat.ANTHROPIC;
        } else {
            // 未知路径 → 404
            ErrorResponse.write(ctx, ProxyErrorCode.PATH_NOT_FOUND,"未知");
            return;
        }
        // 2. 生成请求 ID
        String requestId = IdUtil.generateId("req_");
        // 3. 绑定 Channel 属性（后续 Handler 通过 attr 获取）
        Channel ch = ctx.channel();
        HttpMethod method = request.method();
        ch.attr(ChannelAttributes.REQUEST_METHOD).set(method);
        ch.attr(ChannelAttributes.REQUEST_ID).set(requestId);
        ch.attr(ChannelAttributes.START_TIME).set(System.currentTimeMillis());
        ch.attr(ChannelAttributes.API_FORMAT).set(format);
        ch.attr(ChannelAttributes.INBOUND_PATH).set(path);
        log.debug("请求进入 — requestId: {}, path: {}, format: {}", requestId, path, format);
        // 4. 传递给下一个 Handler（AuthHandler）
        ctx.fireChannelRead(msg);
    }
}