package com.example.utils;

import com.example.constants.ChannelAttributes;
import com.example.pojo.ResolvedRoute;
import com.example.pojo.Usage;
import com.example.pojo.entity.AuditEvent;
import com.example.pojo.enums.ApiFormat;
import com.example.pojo.enums.FilterResult;
import io.netty.channel.Channel;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpMethod;
import lombok.experimental.UtilityClass;
import lombok.extern.slf4j.Slf4j;

import java.nio.charset.StandardCharsets;
import java.util.Date;

/**
 * @author 19146
 * @since 2026/6/21 21:51
 */
@Slf4j
@UtilityClass
public class AuditEventBuilder {

    /**
     * 从 Channel 属性构建 AuditEvent
     *
     * @param channel  Netty Channel（含所有 attr）
     * @param request  原始请求（用于读取请求头/请求体）
     * @param response 响应（可为 null，表示请求被拦截未达上游）
     * @param error    错误信息（可为 null）
     * @return 构建完成的 AuditEvent
     */
    public static AuditEvent build(Channel channel, FullHttpRequest request, FullHttpResponse response, String error) {

        // ===== 基础元数据 =====
        String requestId = channel.attr(ChannelAttributes.REQUEST_ID).get();
        String username = channel.attr(ChannelAttributes.USERNAME).get();
        ApiFormat format = channel.attr(ChannelAttributes.API_FORMAT).get();
        String inboundPath = channel.attr(ChannelAttributes.INBOUND_PATH).get();
        HttpMethod httpMethod = channel.attr(ChannelAttributes.REQUEST_METHOD).get();
        // ===== 路由信息 =====
        ResolvedRoute route = channel.attr(ChannelAttributes.ROUTE).get();
        // ===== 请求体 =====
        byte[] bodyBytes = channel.attr(ChannelAttributes.REQUEST_BODY).get();
        String requestBody = parseBytes(bodyBytes);
        long requestBodySize = bodyBytes != null ? bodyBytes.length : 0;
        // ===== 请求头（脱敏） =====
        // 优先从 Channel attr 读取（异步回调场景无 FullHttpRequest）
        String channelRequestHeaders = channel.attr(ChannelAttributes.REQUEST_HEADERS).get();
        String requestHeaders = channelRequestHeaders != null ? channelRequestHeaders
                : (request != null ? HeaderUtils.sanitizeForAudit(request.headers()) : "");
        // ===== 响应状态码 =====
        // 优先从 Channel attr 读取（流式场景 FullHttpResponse 为 null）
        Integer channelStatus = channel.attr(ChannelAttributes.RESPONSE_STATUS).get();
        int responseStatus = channelStatus != null ? channelStatus : (response != null ? response.status().code() : 0);
        // ===== 响应头 =====
        // 优先从 Channel attr 读取
        String channelResponseHeaders = channel.attr(ChannelAttributes.RESPONSE_HEADERS).get();
        String responseHeaders = channelResponseHeaders != null ? channelResponseHeaders
                : (response != null ? response.headers().toString() : "");
        // ===== 响应体 =====
        // 优先从 Channel attr 读取（UpstreamResponseHandler 已累积并截断）
        // 流式响应通过 SseBodyProcessor 合并为干净的非流式格式
        byte[] channelRespBody = channel.attr(ChannelAttributes.RESPONSE_BODY).get();
        Boolean isStream = channel.attr(ChannelAttributes.STREAM).get();
        boolean stream = isStream != null && isStream;
        String responseBody;
        long responseBodySize;
        if (channelRespBody != null) {
            responseBodySize = channelRespBody.length;
            responseBody = stream
                    ? SseBodyProcessor.process(channelRespBody, format, true)
                    : parseBytes(channelRespBody);
        } else if (response != null) {
            responseBodySize = response.content().readableBytes();
            responseBody = truncateResponseBody(response);
        } else {
            responseBodySize = 0;
            responseBody = "";
        }
        log.debug(responseBody);

        // ===== Token 用量 =====
        Usage usage = channel.attr(ChannelAttributes.USAGE).get();
        long inputTokens = usage != null ? usage.inputTokens() : 0;
        long outputTokens = usage != null ? usage.outputTokens() : 0;

        // ===== 配额估算 =====
        Long quotaEstimate = channel.attr(ChannelAttributes.QUOTA_ESTIMATE).get();
        boolean estimated = usage == null || !usage.hasData();
        long quotaConsumed = usage != null ? usage.totalTokens()
                : (quotaEstimate != null ? quotaEstimate : 0);

        // ===== 过滤结果 =====
        FilterResult filterResult = channel.attr(ChannelAttributes.FILTER_RESULT).get();
        if (filterResult == null) {
            filterResult = FilterResult.PASS;  // 默认通过
        }

        // ===== 延迟计算 =====
        Long startTime = channel.attr(ChannelAttributes.START_TIME).get();
        long latencyMs = startTime != null ? System.currentTimeMillis() - startTime : 0;

        // ===== 流式标记 =====
        // 注意: stream 变量已在响应体处理段提前声明并赋值
        return AuditEvent.builder()
                .requestId(requestId)
                .username(username)
                .apiFormat(format)
                .inboundPath(inboundPath)
                .model(route != null ? route.modelName() : "")
                .baseUrl(route != null ? route.baseUrl() : "")
                .requestMethod(httpMethod.name())
                .requestHeaders(requestHeaders)
                .requestBody(requestBody)
                .requestBodySize(requestBodySize)
                .responseStatus(responseStatus)
                .responseHeaders(responseHeaders)
                .responseBody(responseBody)
                .responseBodySize(responseBodySize)
                .inputTokens(inputTokens)
                .outputTokens(outputTokens)
//                .estimated(estimated)
//                .quotaConsumed(quotaConsumed)
//                .filterResult(filterResult)
//                .filterHits("")  // 由 FilterHandler 填充
                .error(error)
                .latencyMs(latencyMs)
                .stream(stream)
                .requestTime(new Date())
                .build();
    }

    /**
     * 请求体
     */
    private static String parseBytes(byte[] bodyBytes) {
        if (bodyBytes == null || bodyBytes.length == 0) {
            return "";
        }
        return new String(bodyBytes, StandardCharsets.UTF_8);
    }

    /**
     * 响应体
     */
    private static String truncateResponseBody(FullHttpResponse response) {
        if (response == null) {
            return "";
        }
        byte[] bytes = new byte[response.content().readableBytes()];
        response.content().getBytes(response.content().readerIndex(), bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }
}