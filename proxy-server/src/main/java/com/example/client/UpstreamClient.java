package com.example.client;

import com.example.pojo.ResolvedRoute;
import io.netty.bootstrap.Bootstrap;
import io.netty.channel.*;
import io.netty.channel.nio.NioIoHandler;
import io.netty.channel.pool.FixedChannelPool;
import io.netty.channel.socket.nio.NioSocketChannel;
import io.netty.handler.codec.http.HttpClientCodec;
import io.netty.handler.ssl.SslContext;
import io.netty.handler.ssl.SslContextBuilder;
import io.netty.handler.ssl.util.InsecureTrustManagerFactory;
import io.netty.util.concurrent.Future;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.net.ssl.SSLException;
import java.net.InetSocketAddress;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * @author 19146
 * @since 2026/6/21 16:50
 */
@Slf4j
@Component
public class UpstreamClient {

    /**
     * 建连超时（ms）
     */
    @Value("${proxy.upstream.connect-timeout-ms:5000}")
    private int connectTimeoutMs;

    /**
     * 上游 EventLoopGroup（复用 relay-app 的 worker group）
     */
    private final EventLoopGroup upstreamGroup;

    /**
     * 连接池管理器
     */
    private final ChannelPoolManager poolManager;

    /**
     * Bootstrap 缓存 — key = "host:port"
     */
    private final Map<String, Bootstrap> bootstrapCache = new ConcurrentHashMap<>();

    public UpstreamClient(ChannelPoolManager poolManager) {
        this.poolManager = poolManager;
        upstreamGroup = new MultiThreadIoEventLoopGroup(0, NioIoHandler.newFactory());
    }


    public CompletableFuture<Channel> forward(ResolvedRoute route, Consumer<Throwable> onComplete) {
        CompletableFuture<Channel> future = new CompletableFuture<>();
        try {
            Bootstrap client = getOrCreateBootstrap(route);
            FixedChannelPool pool = poolManager.getOrCreate(route.hostPort(), client);
            pool.acquire().addListener((Future<Channel> acquireFuture) -> {
                if (acquireFuture.isSuccess()) {
                    Channel upstreamChannel = acquireFuture.getNow();
                    log.debug("获取上游连接成功: {} -> {}", route.hostPort(), upstreamChannel.id());
                    future.complete(upstreamChannel);
                } else {
                    Throwable cause = acquireFuture.cause();
                    log.warn("获取上游连接失败: {} — {}", route.hostPort(), cause != null ? cause.getMessage() : "timeout");
                    onComplete.accept(cause);
                    future.completeExceptionally(cause != null ? cause : new RuntimeException("连接获取超时"));
                }
            });
        } catch (Exception e) {
            log.error("转发请求失败: {}", route.hostPort(), e);
            onComplete.accept(e);
            future.completeExceptionally(e);
        }
        return future;
    }

    public Bootstrap getOrCreateBootstrap(ResolvedRoute route) {
        return bootstrapCache.computeIfAbsent(route.upstreamHost(), key -> {
            //SslContext 创建一次，所有连接复用
            final SslContext sslCtx;
            try {
                sslCtx = SslContextBuilder.forClient()
                        .trustManager(InsecureTrustManagerFactory.INSTANCE)
                        .build();
            } catch (SSLException e) {
                throw new RuntimeException("TLS 配置失败: " + key, e);
            }
            Bootstrap bootstrap = new Bootstrap();
            bootstrap.group(upstreamGroup)
                    .channel(NioSocketChannel.class)
                    .remoteAddress(new InetSocketAddress(route.upstreamHost(), route.upstreamPort()))
                    .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, connectTimeoutMs)
                    .option(ChannelOption.SO_KEEPALIVE, true)
                    .option(ChannelOption.TCP_NODELAY, true)
                    .handler(new ChannelInitializer<>() {
                        @Override
                        protected void initChannel(Channel ch) throws Exception {
                            ch.pipeline().addFirst("ssl", sslCtx.newHandler(ch.alloc(), route.upstreamHost(), route.upstreamPort()));
                            // HTTP 编解码器：将 FullHttpRequest 编码为字节流发送，并将上游字节流解码为 HttpResponse/HttpContent 供响应处理器使用
                            ch.pipeline().addLast("http-codec", new HttpClientCodec());
                        }
                    });
            log.debug("创建上游 Bootstrap: {}", key);
            return bootstrap;
        });
    }
}