package com.example.pojo;

import com.example.pojo.enums.ApiFormat;
import com.example.pojo.enums.AuthHeaderStyle;

/**
 * 路由解析结果 — Handler 间传递的路由信息
 * <p>
 * 表示一个 (model, format) 被解析到的上游厂商路由信息。
 * 由 RouteResolver 产生，BodyParseHandler 绑定到 Channel，ProxyHandler 消费。
 * <p>
 * 使用 Java record 保证不可变性，线程安全。
 *
 * @param modelName       模型名，如 glm-4, deepseek-chat
 * @param format          入站 API 格式 OPENAI / ANTHROPIC
 * @param baseUrl         基础路径url
 * @param upstreamHost    上游主机地址
 * @param upstreamPort    上游主机端口
 * @param pathPrefix      路径前缀
 * @param tls             是否启用 TLS
 * @param upstreamApiKey  上游真实 API Key（已从 DB 加载）
 * @param authHeaderStyle 上游鉴权头样式 BEARER / X_API_KEY / CUSTOM
 * @author 19146
 * @since 2026/6/21 11:35
 */
public record ResolvedRoute(
        String modelName,
        ApiFormat format,
        String baseUrl,
        String upstreamHost,
        int upstreamPort,
        String pathPrefix,
        boolean tls,
        String upstreamApiKey,
        AuthHeaderStyle authHeaderStyle
) {

    /**
     * 返回 host:port 格式的地址字符串，用于连接池 key
     */
    public String hostPort() {
        return upstreamHost + ":" + upstreamPort;
    }
}