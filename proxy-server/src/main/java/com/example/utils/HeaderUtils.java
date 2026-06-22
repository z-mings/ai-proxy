package com.example.utils;

import com.example.pojo.enums.AuthHeaderStyle;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpHeaders;
import lombok.experimental.UtilityClass;

import java.util.List;
import java.util.Set;

/**
 * HTTP 头处理工具类
 * <p>
 * 职责：
 * 1. 剥离 hop-by-hop 头（转发到上游前移除不需要传播的头部）
 * 2. 替换鉴权头（将平台 Key 替换为上游真实 Key）
 * <p>
 * 参考 RFC 2616 Section 13.5.1 hop-by-hop headers
 *
 * @author 19146
 * @since 2026/6/21 11:47
 */
@UtilityClass
public class HeaderUtils {
    /**
     * 需要脱敏的鉴权相关头集合
     */
    private static final List<String> SENSITIVE_HEADERS = List.of(
            "authorization",
            "x-api-key",
            "api-key",
            "proxy-authorization"
    );


    /**
     * Hop-by-hop 头集合 — 转发时必须剥离
     * Hop-by-hop 头仅对单次 TCP 连接有效，不应传播到上游。
     * End-to-end 头可以安全透传。
     */
    private static final List<String> HOP_BY_HOP_HEADERS = List.of(
            "connection",
            "keep-alive",
            "proxy-authenticate",
            "proxy-authorization",
            "te",
            "trailer",
            "transfer-encoding",
            "upgrade",
            "host",           // Host 由上游连接决定
            "content-length", // Content-Length 可能因注入 stream_options 变化
            "content-encoding"
    );

    /**
     * 代理转发头集合 — 转发时必须剥离，避免暴露网关架构信息
     */
    private static final List<String> FORWARDED_HEADERS = List.of(
            "x-forwarded-proto",   // 原始请求协议（http/https），上游 HTTPS 不应看到 http
            "x-forwarded-for",     // 原始客户端 IP
            "x-forwarded-host",    // 原始 Host
            "x-forwarded-port",    // 原始端口
            "forwarded",           // RFC 7239 标准 Forwarded 头
            "x-real-ip",           // Nginx 风格真实 IP
            "x-forwarded-server"   // 原始服务器
    );


    /**
     * 脱敏鉴权头值 — 用于审计日志
     * <p>
     * 将敏感头值替换为 "[REDACTED]"，保留头名。
     *
     * @param headers 请求头
     * @return 脱敏后的头字符串
     */
    public String sanitizeForAudit(HttpHeaders headers) {
        StringBuilder sb = new StringBuilder();
        for (var entry : headers) {
            String name = entry.getKey().toLowerCase();
            String value = SENSITIVE_HEADERS.contains(name) ? "[REDACTED]" : entry.getValue();
            sb.append(name).append(": ").append(value).append("\n");
        }
        return sb.toString();
    }

    /**
     * 根据鉴权样式设置上游鉴权头（原地修改）
     * <p>
     * 先移除旧的鉴权头，再写入新的上游鉴权头。
     *
     * @param headers        请求头
     * @param authStyle      鉴权头样式
     * @param upstreamApiKey 上游真实 API Key
     */
    public static void replaceAuthHeader(HttpHeaders headers, AuthHeaderStyle authStyle, String upstreamApiKey) {
        // 先移除旧的鉴权相关头
        for (String sensitive : SENSITIVE_HEADERS) {
            headers.remove(sensitive);
        }
        // 按样式设置新鉴权头
        switch (authStyle) {
            case BEARER -> headers.set(HttpHeaderNames.AUTHORIZATION, "Bearer " + upstreamApiKey);
            case X_API_KEY -> headers.set("x-api-key", upstreamApiKey);
        }
    }

    /**
     * 从请求头中剥离 hop-by-hop 头（原地修改）
     *
     * @param headers 请求头
     */
    public static void removeHopByHop(HttpHeaders headers) {
        for (String hopHeader : HOP_BY_HOP_HEADERS) {
            headers.remove(hopHeader);
        }
        // 同时剥离代理转发头，避免泄露网关架构信息
        for (String fwdHeader : FORWARDED_HEADERS) {
            headers.remove(fwdHeader);
        }
    }

}