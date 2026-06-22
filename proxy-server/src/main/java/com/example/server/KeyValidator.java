package com.example.server;

import com.example.constants.ProxyErrorCode;
import com.example.exception.AuthException;
import com.example.mapper.ApiKeyMapper;
import com.example.pojo.entity.ApiKey;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.ContextRefreshedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.stream.Collectors;

/**
 * @author 19146
 * @since 2026/6/21 10:49
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class KeyValidator {

    private final ApiKeyMapper apiKeyMapper;

    private Map<String, ApiKey> keyMap;

    public ApiKey validate(String keyValue) {
        // 1. Key 未提供
        if (keyValue == null || keyValue.isBlank()) {
            throw new AuthException(ProxyErrorCode.MISSING_API_KEY);
        }
        // 2. Key 无效
        ApiKey apiKey = keyMap.get(keyValue);
        if (apiKey == null || !apiKey.isValid()) {
            throw new AuthException(ProxyErrorCode.INVALID_API_KEY);
        }
        return apiKey;
    }

    @EventListener(ContextRefreshedEvent.class)
    public void preloadCache() {
        keyMap = apiKeyMapper.selectActiveStatusList().stream()
                .collect(Collectors.toMap(ApiKey::getKeyValue, a->a));
        log.info("有效API KEY 加载完成");
    }


    public void refreshCache() {
        //todo
    }
}