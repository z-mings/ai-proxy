package com.example.exception;

import com.example.constants.ProxyErrorCode;

/**
 * @author 19146
 * @since 2026/6/20 23:03
 */
public class AuthException extends ProxyException{

    public AuthException(ProxyErrorCode errorCode) {
        super(errorCode);
    }

    public AuthException(ProxyErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}