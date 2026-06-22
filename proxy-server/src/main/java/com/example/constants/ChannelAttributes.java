package com.example.constants;

import com.example.pojo.ResolvedRoute;
import com.example.pojo.Usage;
import com.example.pojo.enums.ApiFormat;
import com.example.pojo.enums.FilterResult;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.util.AttributeKey;
import lombok.experimental.UtilityClass;

/**
 * @author 19146
 * @since 2026/6/20 21:57
 */
@UtilityClass
public class ChannelAttributes {

    /**
     * 请求唯一 ID（UUID v4），由 InboundRouter 生成
     */
    public static final AttributeKey<String> REQUEST_ID =
            AttributeKey.valueOf("REQUEST_ID");

    public static final AttributeKey<HttpMethod> REQUEST_METHOD =
            AttributeKey.valueOf("REQUEST_METHOD");
    /**
     * 调用人员标识（USERNAME），由 AuthHandler 绑定
     */
    public static final AttributeKey<String> USERNAME =
            AttributeKey.valueOf("USERNAME");

    /**
     * 路由解析结果，由 BodyParseHandler 绑定
     */
    public static final AttributeKey<ResolvedRoute> ROUTE =
            AttributeKey.valueOf("ROUTE");

    /**
     * 内容过滤结果，由 FilterHandler 绑定
     */
    public static final AttributeKey<FilterResult> FILTER_RESULT =
            AttributeKey.valueOf("FILTER_RESULT");

    /**
     * 配额预估值（粗估 token 数），由 QuotaHandler 绑定
     */
    public static final AttributeKey<Long> QUOTA_ESTIMATE =
            AttributeKey.valueOf("QUOTA_ESTIMATE");

    /**
     * 请求开始时间（epoch ms），由 InboundRouter 绑定，用于计算延迟
     */
    public static final AttributeKey<Long> START_TIME =
            AttributeKey.valueOf("START_TIME");

    /**
     * 是否流式响应，由 UpstreamResponseHandler 绑定
     */
    public static final AttributeKey<Boolean> STREAM =
            AttributeKey.valueOf("STREAM");

    /**
     * Token 使用量（从 SSE 流中解析），由 UsageSniffer 绑定
     */
    public static final AttributeKey<Usage> USAGE =
            AttributeKey.valueOf("USAGE");

    /**
     * API 格式（OPENAI / ANTHROPIC），由 InboundRouter 绑定
     */
    public static final AttributeKey<ApiFormat> API_FORMAT =
            AttributeKey.valueOf("API_FORMAT");

    /**
     * 入站路径（/chat / /anthropic），由 InboundRouter 绑定
     */
    public static final AttributeKey<String> INBOUND_PATH =
            AttributeKey.valueOf("INBOUND_PATH");

    /**
     * 请求体原始内容（用于审计），由 BodyParseHandler 暂存
     */
    public static final AttributeKey<byte[]> REQUEST_BODY =
            AttributeKey.valueOf("REQUEST_BODY");

    /**
     * 上游响应 HTTP 状态码，由 UpstreamResponseHandler 绑定（用于审计）
     */
    public static final AttributeKey<Integer> RESPONSE_STATUS =
            AttributeKey.valueOf("RESPONSE_STATUS");

    /**
     * 上游响应 Content-Type，由 UpstreamResponseHandler 绑定（用于审计）
     */
    public static final AttributeKey<String> RESPONSE_CONTENT_TYPE =
            AttributeKey.valueOf("RESPONSE_CONTENT_TYPE");

    /**
     * 请求头（已脱敏，JSON 格式），由 BodyParseHandler 绑定（用于审计）
     */
    public static final AttributeKey<String> REQUEST_HEADERS =
            AttributeKey.valueOf("REQUEST_HEADERS");

    /**
     * 上游响应头（原始字符串），由 UpstreamResponseHandler 绑定（用于审计）
     */
    public static final AttributeKey<String> RESPONSE_HEADERS =
            AttributeKey.valueOf("RESPONSE_HEADERS");

    /**
     * 上游响应体，由 UpstreamResponseHandler 累积（用于审计）
     */
    public static final AttributeKey<byte[]> RESPONSE_BODY =
            AttributeKey.valueOf("RESPONSE_BODY");
}