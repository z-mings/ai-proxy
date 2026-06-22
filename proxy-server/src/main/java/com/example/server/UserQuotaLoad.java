package com.example.server;

import com.example.mapper.UserQuotaMapper;
import com.example.pojo.entity.UserQuota;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.ContextRefreshedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * @author 19146
 * @since 2026/6/22 16:56
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class UserQuotaLoad {

    private final UserQuotaMapper userQuotaMapper;
    private final StringRedisTemplate redisTemplate;

    @EventListener(ContextRefreshedEvent.class)
    public void preloadCache() {
        List<UserQuota> userQuotas = userQuotaMapper.selectAll();
        Map<String, String> map = new HashMap<>(userQuotas.size() * 2);
        for (UserQuota userQuota : userQuotas) {
            map.put(QuotaCounter.LIMIT_MONTHLY_KEY_PREFIX + userQuota.getUsername(), userQuota.getMonthlyLimit() + "");
            map.put(QuotaCounter.LIMIT_DAILY_KEY_PREFIX + userQuota.getUsername(), userQuota.getDailyLimit() + "");
        }
        redisTemplate.opsForValue().multiSet(map);
        log.info("限额配置加载完成,数量:{}", map.size());
    }
}