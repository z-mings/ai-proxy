package com.example.server;

import lombok.experimental.UtilityClass;
import lombok.extern.slf4j.Slf4j;

/**
 * @author 19146
 * @since 2026/6/21 15:01
 */
@Slf4j
@UtilityClass
public class QuotaLuaScript {


    /**
     * Lua 脚本模板
     * <p>
     * KEYS[1]: 日计数器 key（quota:daily:{username}:{yyyymmdd}）</br>
     * KEYS[2]: 月计数器 key（quota:monthly:{username}:{yyyymm}）</br>
     * KEYS[3]: 日配额 key（quota:limit:daily:{username}:{yyyymm}）</br>
     * KEYS[4]: 月配额 key（quota:limit:monthly:{username}:{yyyymm}）</br>
     * ARGV[1]: 增量（预估值）</br>
     * ARGV[2]: 日 TTL（秒）</br>
     * ARGV[3]: 月 TTL（秒）</br>
     */
    public static final String LUA_SCRIPT = """
            local increment = tonumber(ARGV[1])
            local daily_ttl = tonumber(ARGV[2])
            local monthly_ttl = tonumber(ARGV[3])
            
            local values = redis.call('MGET', KEYS[1], KEYS[2], KEYS[3], KEYS[4])
            --日用量
            local daily_used = tonumber(values[1] or '0')
            --月用量
            local monthly_used = tonumber(values[2] or '0')
            --日配额
            local daily_limit = tonumber(values[3] or '0')
            --月配额
            local monthly_limit = tonumber(values[4] or '0')
            
            -- 检查日配额
            if daily_limit >= 0 then
                if daily_used + increment > daily_limit then
                    return 'DAILY_EXCEEDED'  -- 日配额超额
                end
            end
            
            -- 检查月配额
            if monthly_limit >= 0 then
                if monthly_used + increment > monthly_limit then
                    return 'MONTHLY_EXCEEDED'  -- 月配额超额
                end
            end
            
            -- 原子递增（记录用量，无论是否有限额 — 用于用量统计）
            local new_daily = redis.call('INCRBY', KEYS[1], increment)
            redis.call('EXPIRE', KEYS[1], daily_ttl)
            
            local new_monthly = redis.call('INCRBY', KEYS[2], increment)
            redis.call('EXPIRE', KEYS[2], monthly_ttl)
            
            return 'OK'  -- 成功
            """;


    public enum Result {
        /**
         * 成功
         */
        OK,
        /**
         * 日配额超额
         */
        DAILY_EXCEEDED,
        /**
         * 月配额超额
         */
        MONTHLY_EXCEEDED,
        /**
         * 错误匹配
         */
        ERROR;
    }

    public static Result resultOf(String value) {
        switch (value) {
            case "OK" -> {
                return Result.OK;
            }
            case "DAILY_EXCEEDED" -> {
                return Result.DAILY_EXCEEDED;
            }
            case "MONTHLY_EXCEEDED" -> {
                return Result.MONTHLY_EXCEEDED;
            }
            case null, default -> {
                log.error("未匹配到，value：{}", value);
                return Result.ERROR;
            }
        }
    }
}