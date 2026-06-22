package com.example.server.handler;

import com.example.constants.ChannelAttributes;
import com.example.constants.ProxyErrorCode;
import com.example.exception.ErrorResponse;
import com.example.exception.RouteException;
import com.example.pojo.ResolvedRoute;
import com.example.pojo.enums.ApiFormat;
import com.example.server.RouteResolver;
import com.example.utils.HeaderUtils;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.HttpResponseStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * 请求体解析 Handler — 提取 model、查找路由、注入 stream_options
 * <p>
 * 职责：
 * 1. 解析 JSON body，提取 model 字段
 * <p>
 * 2. 调用 RouteResolver 查找上游路由
 * <p>
 * 3. OpenAI 流式请求时注入 stream_options.include_usage=true
 * <p>
 * 4. 重算 Content-Length（注入后 body 可能变大）
 * <p>
 * 5. 绑定 ROUTE 到 Channel，暂存原始请求体
 * <p>
 * 注：此 handler 在 EventLoop 线程执行（纯内存操作，无阻塞 I/O）。
 *
 * @author 19146
 * @since 2026/6/21 11:10
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ChannelHandler.Sharable
public class BodyParseHandler extends ChannelInboundHandlerAdapter {

    private final ObjectMapper objectMapper;
    private final RouteResolver routeResolver;

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
        if (!(msg instanceof FullHttpRequest request)) {
            super.channelRead(ctx, msg);
            return;
        }
        try {
            // 1. 读取请求体
            byte[] bodyBytes = readBodyBytes(request);
            String body = new String(bodyBytes, StandardCharsets.UTF_8);
            // 2. 提取 model
            String model = extractModel(body);
            if (model == null || model.isBlank()) {
                ErrorResponse error = ErrorResponse.of(ProxyErrorCode.INVALID_REQUEST, ctx.channel().attr(ChannelAttributes.REQUEST_ID).get());
                error.writeTo(ctx, HttpResponseStatus.BAD_REQUEST);
                return;
            }
            // 3. 获取 API 格式
            ApiFormat format = ctx.channel().attr(ChannelAttributes.API_FORMAT).get();
            // 4. 路由查找
            ResolvedRoute route = routeResolver.resolve(model, format);
            // 5. 绑定 ROUTE 到 Channel
            ctx.channel().attr(ChannelAttributes.ROUTE).set(route);
            // 6. 暂存原始请求体 + 请求头（用于审计）
            ctx.channel().attr(ChannelAttributes.REQUEST_BODY).set(bodyBytes);
            ctx.channel().attr(ChannelAttributes.REQUEST_HEADERS).set(HeaderUtils.sanitizeForAudit(request.headers()));
            // 7. OpenAI 流式请求注入 stream_options.include_usage=true
            FullHttpRequest modifiedRequest = injectStreamOptions(ctx, request, body, format);
            log.debug("路由解析完成 — requestId: {}, model: {} -> {}",
                    ctx.channel().attr(ChannelAttributes.REQUEST_ID).get(), model, route.baseUrl());
            // 8. 传递给下一个 Handler
            ctx.fireChannelRead(modifiedRequest);
        } catch (RouteException e) {
            String requestId = ctx.channel().attr(ChannelAttributes.REQUEST_ID).get();
            log.warn("路由未找到 — requestId: {}", requestId, e);
            ErrorResponse error = ErrorResponse.of(e.getErrorCode(), requestId);
            error.writeTo(ctx, HttpResponseStatus.NOT_FOUND);
        }
    }

    /**
     * 读取请求体字节数组
     */
    private byte[] readBodyBytes(FullHttpRequest request) {
        ByteBuf content = request.content();
        byte[] bytes = new byte[content.readableBytes()];
        content.getBytes(content.readerIndex(), bytes);
        return bytes;
    }

    /**
     * 从请求体中提取 model 字段
     *
     * @param body 请求体 JSON 字符串
     * @return model 值，null 表示未找到
     */
    public String extractModel(String body) {
        try {
            JsonNode root = objectMapper.readTree(body);
            JsonNode modelNode = root.get("model");
            return modelNode != null ? modelNode.asText() : null;
        } catch (Exception e) {
            log.error("提取 model 字段异常", e);
            return null;
        }
    }

    /**
     * OpenAI 流式请求注入 stream_options.include_usage=true
     * <p>
     * 目的：让上游在 SSE 流末尾返回 usage 信息，平台可用于配额修正。
     * Anthropic 格式不需注入（Anthropic 默认在 message_delta 中返回 usage）。
     *
     * @param request 原始请求
     * @param body    请求体 JSON 字符串
     * @param format  API 格式
     * @return 修改后的请求（如果需要）
     */
    private FullHttpRequest injectStreamOptions(ChannelHandlerContext ctx, FullHttpRequest request, String body, ApiFormat format) {
        //todo
        return request;
    }
}