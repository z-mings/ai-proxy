package com.example.utils;

import lombok.experimental.UtilityClass;

/**
 * 配额估算器 — bytes(body)/4 粗估 token 消耗
 * <p>
 * 委托 TokenEstimator 进行粗估计算。
 * 配额预扣阶段使用粗估值，流式响应完成后通过 UsageSniffer 读取真实 usage 进行修正（多退少补）。
 * <p>
 * 估算策略：
 * - bytes(body)/4：1 token ≈ 4 字节（英文），中文约 3-4 字节
 * - 结果标记 estimated=true
 * - 修正公式：delta = realUsage - estInput（可为负数，回补配额）
 *
 * @author 19146
 * @since 2026/6/21 12:05
 */
@UtilityClass
public class QuotaEstimator {
    /**
     * 每 token 估算字节数（divisor）
     * 通常 1 token ≈ 4 字符 ≈ 4 字节（英文），中文约 3-4 字节
     */
    private static final int BYTES_PER_TOKEN_ESTIMATE = 4;


    /**
     * 估算请求体消耗的 token 数
     *
     * @param bodyBytes 请求体字节数组
     * @return 粗估 token 数
     */
    public long estimate(byte[] bodyBytes) {
        if (bodyBytes == null || bodyBytes.length == 0) {
            return 0;
        }
        return Math.max(1, bodyBytes.length / BYTES_PER_TOKEN_ESTIMATE);
    }


    /**
     * 计算配额修正 delta
     *
     * @param estimatedInput 预扣时的粗估输入量
     * @param realUsage      实际用量（从 UsageSniffer 获取）
     * @return 修正值（正数需额外扣减，负数需回退）
     */
    public static long calculateDelta(long estimatedInput, long realUsage) {
        return realUsage - estimatedInput;
    }
}