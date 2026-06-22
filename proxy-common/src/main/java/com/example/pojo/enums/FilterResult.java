package com.example.pojo.enums;

/**
 * 内容过滤结果
 * <p>
 * 由 FilterHandler 产生，后续 Handler（ProxyHandler 跳过转发、AuditWriter 写入）消费。
 *
 * @author 19146
 * @since 2026/6/20 20:37
 */
public enum FilterResult {
    /**
     * 通过过滤，正常转发
     */
    PASS,

    /**
     * 命中敏感词，拦截返回 403
     */
    BLOCKED
}