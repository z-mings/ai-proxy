package com.example.server;

import com.example.server.handler.*;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.*;
import io.netty.channel.nio.NioIoHandler;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.codec.http.HttpObjectAggregator;
import io.netty.handler.codec.http.HttpRequestDecoder;
import io.netty.handler.codec.http.HttpResponseEncoder;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

/**
 * @author 19146
 * @since 2026/6/20 21:27
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ProxyServer implements SmartLifecycle {

    /**
     * 业务监听端口
     */
    @Value("${proxy.server.port:8080}")
    private int port;
    /**
     * Boss 线程数（accept 新连接）
     */
    @Value("${proxy.server.boss-threads:1}")
    private int bossThreads;
    /**
     * Worker 线程数（0 = 自动 = 2*CPU）
     */
    @Value("${proxy.server.worker-threads:0}")
    private int workerThreads;
    /**
     * 请求体最大大小（字节），默认 32MB
     */
    @Value("${proxy.server.max-content-length:33554432}")
    private int maxContentLength;
    /**
     * TCP SYN 队列长度
     */
    @Value("${proxy.server.so-backlog:1024}")
    private int soBacklog;

    private final InboundRouterHandler  inboundRouterHandler;
    private final AuthHandler authHandler;
    private final BodyParseHandler bodyParseHandler;
    private final QuotaHandler quotaHandler;
    private final ProxyHandler proxyHandler;
    private final ExceptionHandler exceptionHandler;

    private EventLoopGroup bossGroup;
    private EventLoopGroup workerGroup;
    private Channel serverChannel;
    /**
     * 生命周期状态
     */
    private volatile boolean running = false;

    @Override
    public void start() {
        bossGroup = new MultiThreadIoEventLoopGroup(bossThreads, NioIoHandler.newFactory());
        workerGroup = new MultiThreadIoEventLoopGroup(workerThreads, NioIoHandler.newFactory());
        ServerBootstrap bootstrap = new ServerBootstrap();
        bootstrap.group(bossGroup, workerGroup)
                .channel(NioServerSocketChannel.class)
                .option(ChannelOption.SO_BACKLOG, soBacklog)
                .childOption(ChannelOption.SO_KEEPALIVE, true)
                .childOption(ChannelOption.TCP_NODELAY, true)
                .childHandler(new ChannelInitializer<SocketChannel>() {
                    @Override
                    public void initChannel(SocketChannel ch) {
                        ChannelPipeline p = ch.pipeline();
                        // ===== HTTP 编解码 =====
                        p.addLast("http-decoder", new HttpRequestDecoder());
                        p.addLast("http-aggregator", new HttpObjectAggregator(maxContentLength));
                        p.addLast("http-encoder", new HttpResponseEncoder());

                        // ===== 业务 Handler（@Sharable 单例） =====
                        p.addLast("inbound-router", inboundRouterHandler);
                        p.addLast("auth-handler", authHandler);
                        p.addLast("body-parse-handler", bodyParseHandler);
                        p.addLast("quota-handler", quotaHandler);
                        p.addLast("proxy-handler", proxyHandler);
                        p.addLast("exception-handler", exceptionHandler);
                    }
                });
        try {
            serverChannel = bootstrap.bind(port).sync().channel();
            running = true;
            log.info("AI代理服务器已启动，监听端口: {}", port);
        } catch (Exception e) {
            log.error("代理服务器启动失败");
            throw new RuntimeException("Failed to start inbound server", e);
        }
    }

    @Override
    public void stop() {
        running = false;
        if (serverChannel != null) {
            serverChannel.close();
        }
        if (bossGroup != null) {
            bossGroup.shutdownGracefully();
        }
        if (workerGroup != null) {
            workerGroup.shutdownGracefully();
        }
        log.info("AI 代理服务器已停止");
    }

    @Override
    public void stop(Runnable callback) {
        stop();
        callback.run();
    }

    @Override
    public boolean isRunning() {
        return running;
    }
}