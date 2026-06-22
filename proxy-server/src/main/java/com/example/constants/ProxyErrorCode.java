package com.example.constants;

import lombok.Getter;

/**
 * 中继平台错误码枚举
 * <p>
 * 统一错误响应格式：{error: {type, code, message, request_id}}
 * <p>
 * 错误码分类：
 * - authentication_error: 鉴权相关（missing_api_key, invalid_api_key）
 * - invalid_request_error: 请求相关（invalid_request, model_not_found, path_not_found, request_too_large, content_filtered, quota_exceeded）
 * - server_error: 服务端相关（upstream_unreachable, service_busy, internal_error）
 *
 * @author 19146
 * @since 2026/6/20 21:56
 */
@Getter
public enum ProxyErrorCode {

    // ==================== 鉴权错误 ====================
    /**
     * 未提供 API Key
     */
    MISSING_API_KEY("authentication_error", "missing_api_key", "未提供 API Key", 401),

    /**
     * API Key 无效或已过期
     */
    INVALID_API_KEY("authentication_error", "invalid_api_key", "API Key 无效或已过期", 401),

    // ==================== 请求错误 ====================
    /**
     * 请求体不是合法 JSON
     */
    INVALID_REQUEST("invalid_request_error", "invalid_request", "请求体不是合法 JSON",400),

    /**
     * 模型路由不存在
     */
    MODEL_NOT_FOUND("invalid_request_error", "model_not_found", "未找到模型路由", 404),

    /**
     * 路径不支持
     */
    PATH_NOT_FOUND("invalid_request_error", "path_not_found", "不支持的请求路径", 404),

    /**
     * 请求体超过大小限制
     */
    REQUEST_TOO_LARGE("invalid_request_error", "request_too_large", "请求体超过大小限制", 413),

    /**
     * 内容过滤命中
     */
    CONTENT_FILTERED("invalid_request_error", "content_filtered", "请求内容包含敏感词", 403),

    /**
     * 配额不足
     */
    QUOTA_EXCEEDED("invalid_request_error", "quota_exceeded", "配额不足，今日用量已达上限", 429),

    // ==================== 服务端错误 ====================
    /**
     * 上游服务不可达
     */
    UPSTREAM_UNREACHABLE("server_error", "upstream_unreachable", "上游服务不可达", 502),

    /**
     * 服务繁忙
     */
    SERVICE_BUSY("server_error", "service_busy", "服务繁忙，请稍后重试", 503),

    /**
     * 内部错误
     */
    INTERNAL_ERROR("server_error", "internal_error", "内部服务错误", 500);

    /**
     * 错误大类
     */
    private final String type;
    /**
     * 具体错误码
     */
    private final String code;
    /**
     * 中文人类可读消息
     */
    private final String message;
    /**
     * http状态码
     */
    private final int httpStatus;

    ProxyErrorCode(String type, String code, String message, int httpStatus) {
        this.type = type;
        this.code = code;
        this.message = message;
        this.httpStatus = httpStatus;
    }
}