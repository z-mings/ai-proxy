package com.example.server;

import com.example.constants.ChannelAttributes;
import com.example.mapper.UserQuotaMapper;
import com.example.pojo.Usage;
import com.example.utils.QuotaEstimator;
import io.netty.channel.Channel;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.ContextRefreshedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Redis 配额计数器 — Lua 原子预扣 + 回补修正
 * <p>
 * 职责：
 * 1. 执行 Lua 脚本原子检查并递增日/月配额计数器
 * 2. 修正方法：increment(quotaKey, delta)（delta 可为负数）
 * 3. 限额缓存：opsForValue set 5min TTL
 * <p>
 * Redis Key 设计：
 * - 日计数: quota:daily:{username}:{yyyymmdd}    TTL 48h
 * - 月计数: quota:monthly:{username}:{yyyymm}    TTL 35d
 * - 日限额缓存: quota:limit:daily:{username}
 * - 月限额缓存: quota:limit:monthly:{username}
 *
 * @author 19146
 * @since 2026/6/21 14:48
 */
@Slf4j
@Component
public class QuotaCounter {

    /**
     * 日计数器 TTL（小时）
     */
    private final int dailyTtlHours = 48 * 60 * 60;

    /**
     * 月计数器 TTL（天）
     */
    private final int monthlyTtlDays = 35 * 24 * 60 * 60;

    /**
     * 限额缓存 TTL（分钟）
     */
    private final int limitCacheTtlMinutes = 5 * 60;

    public static final String LIMIT_DAILY_KEY_PREFIX =  "quota:limit:daily:";
    public static final String LIMIT_MONTHLY_KEY_PREFIX =  "quota:limit:monthly:";

    private final StringRedisTemplate redisTemplate;
    /**
     * Lua 脚本
     */
    private final DefaultRedisScript<String> luaScript;

    public QuotaCounter(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
        this.luaScript = new DefaultRedisScript<>();
        this.luaScript.setScriptText(QuotaLuaScript.LUA_SCRIPT);
        this.luaScript.setResultType(String.class);
    }


    /**
     * 原子预扣 — 检查并递增日/月配额
     * <p>
     * 注意：即使 dailyLimit=0 或 monthlyLimit=0（不限量），仍然递增计数器
     * 用于用量记录，只是不进行超限检查。
     *
     * @param username  人员标识
     * @param increment 预估消耗量
     * @return Lua 脚本执行结果
     */
    public QuotaLuaScript.Result preDeduct(String username, long increment) {
        if (increment <= 0) {
            return QuotaLuaScript.Result.OK;  // 不需要扣减
        }
        String dailyKey = dailyKey(username);
        String monthlyKey = monthlyKey(username);
        String dailyLimitKey = LIMIT_DAILY_KEY_PREFIX + username;
        String monthlyLimitKey = LIMIT_MONTHLY_KEY_PREFIX + username;
        List<String> keys = List.of(dailyKey, monthlyKey, dailyLimitKey, monthlyLimitKey);
        List<Object> args = List.of(
                String.valueOf(increment),
                String.valueOf(dailyTtlHours),   // 日 TTL（秒）
                String.valueOf(monthlyTtlDays)  // 月 TTL（秒）
        );
        try {
            String result = redisTemplate.execute(luaScript, keys, args.toArray());
            return QuotaLuaScript.resultOf(result);
        } catch (Exception e) {
            log.error("Redis Lua 脚本执行失败 — username: {}, increment: {}", username, increment, e);
            return QuotaLuaScript.Result.ERROR;
        }
    }

    /**
     * 日计数器 Key：quota:daily:{username}:{yyyymmdd}
     */
    public static String dailyKey(String username) {
        String today = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE);
        return "quota:daily:" + username + ":" + today;
    }

    /**
     * 月计数器 Key：quota:monthly:{username}:{yyyymm}
     */
    public static String monthlyKey(String username) {
        String month = YearMonth.now().format(DateTimeFormatter.ofPattern("yyyyMM"));
        return "quota:monthly:" + username + ":" + month;
    }

    /**
     * 配额修正 — 在 ProxyHandler / UpstreamResponseHandler 完成回调中调用
     *
     * @param channel  Netty Channel（含所有 attr）
     * @param error    上游错误（非 null 表示转发失败）
     * @param filtered 是否被内容过滤拦截
     */
    public void reconcile(Channel channel, Throwable error, boolean filtered) {
        String username = channel.attr(ChannelAttributes.USERNAME).get();
        Long estInput = channel.attr(ChannelAttributes.QUOTA_ESTIMATE).get();

        if (estInput == null || estInput == 0) {
            // 无预扣，无需修正
            return;
        }

        String requestId = channel.attr(ChannelAttributes.REQUEST_ID).get();

        Thread.startVirtualThread(() -> {
            try {
                if (error != null || filtered) {
                    // 错误或过滤 → 全额退回预扣
                    reconcile(username, -estInput);
                    log.debug("配额全额退回 — requestId: {}, reason: {}",
                            requestId, error != null ? "upstream_error" : "filtered");
                } else {
                    // 读取真实 usage 修正
                    Usage usage = channel.attr(ChannelAttributes.USAGE).get();
                    if (usage != null && usage.hasData()) {
                        long delta = QuotaEstimator.calculateDelta(estInput, usage.totalTokens());
                        reconcile(username, delta);
                        log.debug("配额修正完成 — requestId: {}, estInput: {}, realUsage: {}, delta: {}",
                                requestId, estInput, usage.totalTokens(), delta);
                    } else {
                        // 未读到 usage → 保留预扣（标记 estimated=true）
                        log.debug("未读到真实 usage，保留预扣 — requestId: {}, estInput: {}", requestId, estInput);
                    }
                }
            } catch (Exception e) {
                log.error("配额修正异常 — requestId: {}", requestId, e);
            }
        });
    }


    /**
     * 配额修正 — 多退少补
     * delta = realUsage - estimatedInput
     * - delta > 0：实际用量大于预估，需额外扣减
     * - delta < 0：实际用量小于预估，需回退
     * - delta = 0：无需修正
     *
     * @param username 人员标识
     * @param delta   修正值
     */
    public void reconcile(String username, long delta) {
        if (delta == 0) {
            return;
        }
        String dailyKey = dailyKey(username);
        String monthlyKey = monthlyKey(username);
        try {
            // 日修正
            Long newDaily = redisTemplate.opsForValue().increment(dailyKey, delta);
            if (newDaily != null && newDaily < 0) {
                redisTemplate.opsForValue().set(dailyKey, "0");  // 防止负数
            }
            // 月修正
            Long newMonthly = redisTemplate.opsForValue().increment(monthlyKey, delta);
            if (newMonthly != null && newMonthly < 0) {
                redisTemplate.opsForValue().set(monthlyKey, "0");
            }
            log.debug("配额修正完成 — username: {}, delta: {}", username, delta);
        } catch (Exception e) {
            log.error("配额修正失败 — username: {}, delta: {}", username, delta, e);
        }
    }
}