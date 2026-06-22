package com.example.pojo.enums;

/**
 * API 格式 — 入站请求的协议格式
 * <p>
 * 由 InboundRouter 根据请求路径判定：
 * - /chat/completions → OPENAI
 * - /v1/messages → ANTHROPIC
 *
 * @author 19146
 * @since 2026/6/20 20:36
 */
public enum ApiFormat {
    /**
     * OpenAI 兼容格式（路径 /chat）
     */
    OPENAI,

    /**
     * Anthropic 兼容格式（路径 /anthropic）
     */
    ANTHROPIC
}