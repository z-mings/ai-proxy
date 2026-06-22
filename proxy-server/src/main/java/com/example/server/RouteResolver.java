package com.example.server;

import com.example.exception.RouteException;
import com.example.mapper.ModelRouteMapper;
import com.example.pojo.ResolvedRoute;
import com.example.pojo.entity.ApiKey;
import com.example.pojo.entity.ModelRoute;
import com.example.pojo.enums.ApiFormat;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.ContextRefreshedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.UrlResource;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 路由解析器 — HashMap<(model, format), ResolvedRoute> 精确匹配
 * <p>
 * 职责：
 * 1. 根据 model + format 在内存 HashMap 中精确查找路由（O(1) 时间复杂度）
 * <p>
 * 2. 支持通过 updateRoutes() 热刷新路由表（原子替换 map 引用）
 * <p>
 * 路由键格式：model + ":" + format（如 "glm-4:OPENAI"）
 * <p>
 * 查找规则：
 * - 精确匹配：model 和 format 必须完全一致
 * - 未命中：抛出 RouteException（model_not_found）
 * - 多 format：同一 model 可同时有 OPENAI 和 ANTHROPIC 两条路由
 *
 * @author 19146
 * @since 2026/6/21 11:32
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RouteResolver {

    /**
     * 路由 HashMap — key = "model:format", value = ResolvedRoute
     * volatile 保证多线程读写的可见性
     */
    private volatile Map<String, ResolvedRoute> routeMap;

    private final ModelRouteMapper modelRouteMapper;

    /**
     * 解析路由 — 根据 model + format 查找上游路由信息
     *
     * @param model  请求的模型名
     * @param format API 格式
     * @return 解析后的路由信息
     * @throws RouteException 路由未找到时抛出
     */
    public ResolvedRoute resolve(String model, ApiFormat format) {
        Objects.requireNonNull(model, "model 不能为 null");
        Objects.requireNonNull(format, "format 不能为 null");
        String key = buildKey(model, format);
        ResolvedRoute route = routeMap.get(key);
        if (route == null) {
            throw new RouteException("未找到模型路由: model=" + model + ", format=" + format);
        }
        return route;
    }

    /**
     * 构建路由查找键
     */
    private static String buildKey(String model, ApiFormat format) {
        return model + ":" + format.name();
    }

    @EventListener(ContextRefreshedEvent.class)
    public void preloadCache() {
        routeMap = modelRouteMapper.selectActiveStatusList().stream()
                .map(this::toResolvedRoute)
                .collect(Collectors.toMap(a -> buildKey(a.modelName(), a.format()), a -> a));
        log.info("有效模型加载完成");
    }

    public ResolvedRoute toResolvedRoute(ModelRoute modelRoute) {
        String baseUrl = modelRoute.getBaseUrl();
        boolean tls = baseUrl.startsWith("https://");
        String host;
        int port;
        String pathPrefix;
        try {
            URI uri = new URI(baseUrl);
            host = uri.getHost();
            port = uri.getPort();
            pathPrefix = uri.getPath();
            if (port == -1) {
                port = tls ? 443 : 80;
            }
        } catch (URISyntaxException e) {
            throw new RuntimeException(e);
        }
        return new ResolvedRoute(modelRoute.getModelName(), modelRoute.getInboundFormat(), baseUrl, host,
                port, pathPrefix, tls, modelRoute.getUpstreamApiKey(), modelRoute.getAuthHeaderStyle());
    }

    public void refreshCache() {
        //todo
    }
}