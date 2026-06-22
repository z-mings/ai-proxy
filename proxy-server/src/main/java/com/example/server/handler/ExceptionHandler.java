package com.example.server.handler;

import com.example.constants.ChannelAttributes;
import com.example.constants.ProxyErrorCode;
import com.example.exception.ErrorResponse;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.handler.codec.http.HttpResponseStatus;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 末端异常处理 Handler — 管线最后一个 Handler
 * <p>
 * 职责：
 * 1. 捕获所有未被前置 Handler 处理的异常
 * 2. 若尚未发送响应头 → 返回 500 JSON 错误
 * 3. 若已发送响应头（流式中断）→ 强制关闭连接
 * 4. 记录错误日志（含 request_id）
 * <p>
 * 注：此 handler 不处理上游返回的正常 HTTP 错误（4xx/5xx 原样透传）。
 * 仅处理平台内部未预期的异常。
 *
 * @author 19146
 * @since 2026/6/21 16:28
 */
@Slf4j
@Component
@ChannelHandler.Sharable
public class ExceptionHandler extends ChannelInboundHandlerAdapter {

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
        String requestId = ctx.channel().attr(ChannelAttributes.REQUEST_ID).get();

        // 判断是否已发送响应头
        boolean responseSent = ctx.channel().attr(ChannelAttributes.STREAM).get() != null;

        if (responseSent) {
            // 已发送响应头（流式中断）→ 只能强制关闭连接
            log.error("流式请求异常，强制关闭连接 — requestId: {}", requestId, cause);
            ctx.close();
        } else {
            // 尚未发送响应 → 返回 500 错误
            log.error("请求处理异常 — requestId: {}", requestId, cause);
            ErrorResponse error = ErrorResponse.of(ProxyErrorCode.INTERNAL_ERROR, requestId);
            error.writeTo(ctx, HttpResponseStatus.INTERNAL_SERVER_ERROR);
        }
    }
}