package com.example.client;

import io.netty.bootstrap.Bootstrap;
import io.netty.channel.Channel;
import io.netty.channel.ChannelOption;
import io.netty.channel.pool.ChannelPoolHandler;
import io.netty.channel.pool.FixedChannelPool;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 上游连接池管理器 — 按 host:port 分组管理 FixedChannelPool
 * <p>
 * 职责：
 * 1. 按 host:port 创建和管理 FixedChannelPool（每 host 上限 50 连接）
 * 2. computeIfAbsent 避免重复创建
 * 3. 提供连接借取方法
 * <p>
 * 连接池策略：
 * - FixedChannelPool 简单可靠，用完排队等待（pendingAcquireTimeout=10s）
 * - 每 host 上限 50，上游主机少（≤ 20），最大 1000 并发连接
 * - 连接超时 10s 后返回 502
 *
 * @author 19146
 * @since 2026/6/21 17:04
 */
@Slf4j
@Component
public class ChannelPoolManager {

    /**
     * 每 host 最大连接数
     */
    @Value("${proxy.upstream.max-connections-per-host:500}")
    private int maxConnectionsPerHost;

    /**
     * 借连接等待超时（ms），Netty FixedChannelPool 构造参数为 int
     */
    @Value("${proxy.upstream.pending-acquire-timeout-ms:10000}")
    private int pendingAcquireTimeoutMs;

    /**
     * 连接池缓存 — key = "host:port", value = FixedChannelPool
     */
    private final Map<String, FixedChannelPool> poolMap = new ConcurrentHashMap<>();


    /**
     * 获取或创建上游连接池
     * 使用 computeIfAbsent 保证同一 host:port 只有一个连接池。
     *
     * @param hostPort host:port 格式的地址
     * @param bootstrap 对应上游的 Bootstrap（含 TLS 配置）
     * @return FixedChannelPool 实例
     */
    public FixedChannelPool getOrCreate(String hostPort, Bootstrap bootstrap) {
        return poolMap.computeIfAbsent(hostPort, key -> {
            log.info("创建上游连接池: {} (maxConnections={})", key, maxConnectionsPerHost);

            return new FixedChannelPool(
                    bootstrap,
                    new ChannelPoolHandler() {
                        @Override
                        public void channelReleased(Channel ch) {
                            // 连接归还池中，可用于下次请求
                        }

                        @Override
                        public void channelAcquired(Channel ch) {
                            // 连接已借出
                        }

                        @Override
                        public void channelCreated(Channel ch) {
                            // 新连接已创建
                            ch.config().setOption(ChannelOption.SO_KEEPALIVE, true);
                            ch.config().setOption(ChannelOption.TCP_NODELAY, true);
                        }
                    },
                    maxConnectionsPerHost,
                    pendingAcquireTimeoutMs
            );
        });
    }

    /**
     * 关闭所有连接池（用于优雅停机）
     */
    public void shutdown() {
        log.info("关闭上游连接池，总数: {}", poolMap.size());
        poolMap.forEach((key, pool) -> {
            try {
                pool.close();
                log.debug("连接池已关闭: {}", key);
            } catch (Exception e) {
                log.error("关闭连接池失败: {}", key, e);
            }
        });
        poolMap.clear();
    }
}