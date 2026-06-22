package com.example.pojo.enums;

/**
 * 上游鉴权头样式 — 向上游厂商发送鉴权信息的方式
 * <p>
 * 映射规则：
 * | Style     | Header 格式                                   |
 * |-----------|-----------------------------------------------|
 * | BEARER    | Authorization: Bearer {upstream_api_key}       |
 * | X_API_KEY | x-api-key: {upstream_api_key}                  |
 * | CUSTOM    | 按 customAuth JSONB 模板（暂不实现）        |
 *
 * @author 19146
 * @since 2026/6/20 21:03
 */
public enum AuthHeaderStyle {

    /**
     * Bearer Token 方式
     */
    BEARER,

    /**
     * x-api-key Header 方式
     */
    X_API_KEY
}