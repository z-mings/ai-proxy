package com.example.pojo;

/**
 * Token 使用量统计
 * <p>
 * 记录单次 API 调用的 input/output token 数。
 * 由 UsageSniffer 从 SSE 响应流中解析，用于配额修正。
 *
 * @author 19146
 * @since 2026/6/21 16:49
 */
public record Usage(
        long inputTokens,
        long outputTokens,
        long cacheHitTokens,
        long cacheMissTokens,
        long totalTokens
) {
    /**
     * 空用量（SSE 解析失败或未读到 usage 信息时使用）
     */
    public static final Usage EMPTY = new Usage(0, 0, 0, 0,0);

    /**
     * 是否有有效用量数据
     */
    public boolean hasData() {
        return inputTokens > 0 || outputTokens > 0;
    }
}