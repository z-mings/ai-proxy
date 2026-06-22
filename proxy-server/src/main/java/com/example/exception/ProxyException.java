package com.example.exception;

import com.example.constants.ProxyErrorCode;

/**
 * AI Proxy 平台基础异常
 * <p>
 * 所有平台主动产生的异常均继承此类，携带统一错误码。
 * 由 ExceptionHandler 捕获并转换为统一 JSON 错误响应。
 *
 * @author 19146
 * @since 2026/6/20 23:02
 */
public class ProxyException extends RuntimeException {

    /**
     * 统一错误码
     */
    private final ProxyErrorCode errorCode;

    /**
     * 使用错误码构造
     *
     * @param errorCode 统一错误码
     */
    public ProxyException(ProxyErrorCode errorCode) {
        super(errorCode.getMessage());
        this.errorCode = errorCode;
    }

    /**
     * 使用错误码和自定义消息构造
     *
     * @param errorCode 统一错误码
     * @param message   自定义消息（覆盖默认中文消息）
     */
    public ProxyException(ProxyErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    /**
     * 使用错误码和原始异常构造
     *
     * @param errorCode 统一错误码
     * @param cause     原始异常
     */
    public ProxyException(ProxyErrorCode errorCode, Throwable cause) {
        super(errorCode.getMessage(), cause);
        this.errorCode = errorCode;
    }

    public ProxyErrorCode getErrorCode() {
        return errorCode;
    }
}