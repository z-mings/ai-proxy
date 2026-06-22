package com.example.exception;

import com.example.constants.ProxyErrorCode;

/**
 * 路由异常 — 模型路由未找到
 *
 * @author 19146
 * @since 2026/6/21 11:44
 */
public class RouteException extends ProxyException {

    public RouteException() {
        super(ProxyErrorCode.MODEL_NOT_FOUND);
    }

    public RouteException(String message) {
        super(ProxyErrorCode.MODEL_NOT_FOUND, message);
    }
}