package com.example.exception;

import com.example.constants.ProxyErrorCode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.http.*;

import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * @author 19146
 * @since 2026/6/20 21:54
 */
public record ErrorResponse(
        String type,
        String code,
        String message,
        String requestId
) {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /**
     * 从错误码和请求 ID 构造错误响应
     *
     * @param errorCode 统一错误码
     * @param requestId 请求追踪 ID（未知时为 "unknown"）
     * @return ErrorResponse 实例
     */
    public static ErrorResponse of(ProxyErrorCode errorCode, String requestId) {
        return new ErrorResponse(
                errorCode.getType(),
                errorCode.getCode(),
                errorCode.getMessage(),
                requestId != null ? requestId : "unknown"
        );
    }

    public static void write(ChannelHandlerContext ctx, ProxyErrorCode errorCode, String requestId) {
        ErrorResponse response = new ErrorResponse(
                errorCode.getType(),
                errorCode.getCode(),
                errorCode.getMessage(),
                requestId != null ? requestId : "unknown"
        );
        response.writeTo(ctx, HttpResponseStatus.valueOf(errorCode.getHttpStatus()));
    }

    /**
     * 将错误响应直接写入 Channel 并关闭连接
     *
     * @param ctx    ChannelHandlerContext
     * @param status HTTP 状态码
     */
    public void writeTo(ChannelHandlerContext ctx, HttpResponseStatus status) {
        try {
            byte[] json = toJsonBytes();
            FullHttpResponse response = new DefaultFullHttpResponse(
                    HttpVersion.HTTP_1_1,
                    status,
                    Unpooled.wrappedBuffer(json)
            );
            response.headers()
                    .set(HttpHeaderNames.CONTENT_TYPE, "application/json; charset=utf-8")
                    .set(HttpHeaderNames.CONTENT_LENGTH, json.length);
            ctx.writeAndFlush(response).addListener(ChannelFutureListener.CLOSE);
        } catch (Exception e) {
            // JSON 序列化失败，返回极简错误
            String fallback = "{\"error\":{\"code\":\"internal_error\",\"message\":\"内部错误\"}}";
            byte[] fallbackBytes = fallback.getBytes(StandardCharsets.UTF_8);
            FullHttpResponse response = new DefaultFullHttpResponse(
                    HttpVersion.HTTP_1_1,
                    HttpResponseStatus.INTERNAL_SERVER_ERROR,
                    Unpooled.wrappedBuffer(fallbackBytes)
            );

            response.headers().set(HttpHeaderNames.CONTENT_TYPE, HttpHeaderValues.APPLICATION_JSON);
            response.headers().set(HttpHeaderNames.CONTENT_LENGTH, fallbackBytes.length);
            ctx.writeAndFlush(response).addListener(ChannelFutureListener.CLOSE);
        }
    }

    /**
     * 序列化为 JSON 字节数组
     */
    private byte[] toJsonBytes() throws Exception {
        return MAPPER.writeValueAsBytes(Map.of("error", this));
    }
}