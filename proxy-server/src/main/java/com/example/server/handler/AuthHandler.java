package com.example.server.handler;

import com.example.constants.ChannelAttributes;
import com.example.constants.ProxyErrorCode;
import com.example.exception.AuthException;
import com.example.exception.ErrorResponse;
import com.example.pojo.entity.ApiKey;
import com.example.pojo.enums.ApiFormat;
import com.example.server.KeyValidator;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.HttpResponseStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * @author 19146
 * @since 2026/6/20 22:55
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ChannelHandler.Sharable
public class AuthHandler extends ChannelInboundHandlerAdapter {

    private final KeyValidator keyValidator;

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
        if (!(msg instanceof FullHttpRequest request)) {
            super.channelRead(ctx, msg);
            return;
        }
        try {
            // 1. 提取 Key 值
            String keyValue = extractKey(ctx, request);
            if (keyValue == null || keyValue.isBlank()) {
                throw new AuthException(ProxyErrorCode.MISSING_API_KEY);
            }
            // 2. 校验 Key 有效性（纯内存，无阻塞）
            ApiKey apiKey = keyValidator.validate(keyValue);
            // 3. 绑定 username 到 Channel
            ctx.channel().attr(ChannelAttributes.USERNAME).set(apiKey.getUsername());
            log.debug("鉴权通过 — requestId: {}, username: {}",
                    ctx.channel().attr(ChannelAttributes.REQUEST_ID).get(), apiKey.getUsername());
            // 4. 传递给下一个 Handler（BodyParseHandler）
            ctx.fireChannelRead(msg);
        } catch (AuthException e) {
            // 鉴权失败 → 401
            String requestId = ctx.channel().attr(ChannelAttributes.REQUEST_ID).get();
            log.warn("鉴权失败 — requestId: {}, reason: {}", requestId, e.getMessage());
            ErrorResponse error = ErrorResponse.of(e.getErrorCode(), requestId);
            error.writeTo(ctx, HttpResponseStatus.valueOf(e.getErrorCode().getHttpStatus()));
        }

    }

    /**
     * 从请求头中提取平台 API Key
     * <p>
     * 1. OPENAI:  Authorization: Bearer {key}
     * 2. ANTHROPIC:  x-api-key: {key}
     *
     * @param request HTTP 请求
     * @return Key 值，null 表示未提供
     */
    private String extractKey(ChannelHandlerContext ctx, FullHttpRequest request) {
        ApiFormat apiFormat = ctx.channel().attr(ChannelAttributes.API_FORMAT).get();
        if (apiFormat == ApiFormat.OPENAI) {
            String auth = request.headers().get("Authorization");
            if (auth != null && auth.startsWith("Bearer ")) {
                return auth.substring(7).trim();
            }
        } else if (apiFormat == ApiFormat.ANTHROPIC) {
            String xApiKey = request.headers().get("x-api-key");
            if (xApiKey != null) {
                return xApiKey.trim();
            }
        }
        return null;
    }
}