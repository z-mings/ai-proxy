package com.example.pojo.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.example.pojo.enums.ApiFormat;
import com.example.pojo.enums.FilterResult;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;

/**
 * @author 19146
 * @since 2026/6/20 20:35
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("ai_audit_event")
public class AuditEvent {

    /**
     * 请求唯一 ID（UUID）
     */
    @TableId
    private String requestId;
    /**
     * 调用人员标识
     */
    private String username;
    /**
     * API 格式：OPENAI / ANTHROPIC
     */
    private ApiFormat apiFormat;
    /**
     * 入站路径
     */
    private String inboundPath;
    /**
     * 请求的 model 参数
     */
    private String model;
    /**
     * 上游模型名
     */
    private String upModel;
    /**
     * 上游 baseUrl
     */
    private String baseUrl;
    /**
     * 请求方法（固定 POST）
     */
    private String requestMethod;
    /**
     * 请求头（已脱敏）
     */
    private String requestHeaders;
    /**
     * 请求体
     */
    private String requestBody;
    /**
     * 原始请求体大小
     */
    private Long requestBodySize;
    /**
     * 响应 HTTP 状态码
     */
    private Integer responseStatus;
    /**
     * 响应头
     */
    private String responseHeaders;
    /**
     * 响应体
     */
    private String responseBody;
    /**
     * 原始响应体大小
     */
    private Long responseBodySize;
    /**
     * 输入 token 数
     */
    private Long inputTokens;
    /**
     * 输出 token 数
     */
    private Long outputTokens;
    /**
     * token缓存命中数
     */
    private Long cacheHitTokens;
    /**
     * token缓存未命中数
     */
    private Long cacheMissTokens;
    /**
     * 该请求中，所有 token 的数量
     */
    private Long totalTokens;
    /**
     * 是否为粗估值（1=粗估, 0=真实 usage）
     */
    private String estimated;
    /**
     * 过滤结果：PASS / BLOCKED
     */
    private FilterResult filterResult;
    /**
     * 命中的敏感词列表
     */
    private String filterHits;
    /**
     * 错误类型（如 stream_broken）
     */
    private String error;
    /**
     * 端到端延迟（ms）
     */
    private Long latencyMs;
    /**
     * 是否流式响应
     */
    private Boolean stream;
    /**
     * 事件时间
     */
    private Date requestTime;
}