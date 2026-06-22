package com.example.server.handler;

import com.example.constants.ChannelAttributes;
import com.example.constants.ProxyErrorCode;
import com.example.exception.ErrorResponse;
import com.example.server.QuotaCounter;
import com.example.server.QuotaLuaScript;
import com.example.utils.QuotaEstimator;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.HttpResponseStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 配额管控 Handler — 转发前预扣 + 完成后修正
 * <p>
 * 职责：
 * 1. 转发前：粗估输入 token 量 → 从缓存或 PG 加载限额 → Lua 原子预扣
 * 2. 超额：返回 429 quota_exceeded，不转发
 * 3. 完成后回调：通过 UsageSniffer 读取真实 usage，修正配额（多退少补）
 * <p>
 * 配额预扣流程：
 * estInput = bytes(body) / 4
 * limit = Redis缓存 → 未命中 → PG查询 → 写入缓存
 * result = Lua(preDeduct)
 * if result != OK → 429
 * else → 绑定 QUOTA_ESTIMATE，继续管线
 * <p>
 * 配额修正流程（在 ProxyHandler 完成回调中执行）：
 * if error or filtered → 全额退回预扣
 * else if hasUsage → delta = realUsage - estInput → 修正
 * else → 保留预扣（记录 estimated=true）
 *
 * @author 19146
 * @since 2026/6/21 12:00
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ChannelHandler.Sharable
public class QuotaHandler extends ChannelInboundHandlerAdapter {

    private final QuotaCounter quotaCounter;

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
        if (!(msg instanceof FullHttpRequest)) {
            super.channelRead(ctx, msg);
            return;
        }
        String username = ctx.channel().attr(ChannelAttributes.USERNAME).get();
        String requestId = ctx.channel().attr(ChannelAttributes.REQUEST_ID).get();
        // 粗估 token 消耗
        // 注意：不能直接调 request.content().array() — HttpObjectAggregator 产出的是
        // Netty direct buffer（堆外内存），.array() 会抛 UnsupportedOperationException。
        // BodyParseHandler 已将原始 body 存入 Channel attr，直接复用即可。
        byte[] bodyBytes = ctx.channel().attr(ChannelAttributes.REQUEST_BODY).get();
        long estInput = QuotaEstimator.estimate(bodyBytes);
        //预扣
        QuotaLuaScript.Result result = quotaCounter.preDeduct(username, estInput);
        switch (result) {
            case OK, ERROR -> {
                // 预扣成功 → 绑定估算值，继续管线
                ctx.channel().attr(ChannelAttributes.QUOTA_ESTIMATE).set(estInput);
                log.debug("配额预扣成功 — requestId: {}, username: {}, estInput: {}", requestId, username, estInput);
                ctx.fireChannelRead(msg);
            }
            case DAILY_EXCEEDED -> {
                log.warn("日配额超额 — requestId: {}, username: {}", requestId, username);
                ErrorResponse error = ErrorResponse.of(ProxyErrorCode.QUOTA_EXCEEDED, requestId);
                error.writeTo(ctx, HttpResponseStatus.TOO_MANY_REQUESTS);
            }
            case MONTHLY_EXCEEDED -> {
                log.warn("月配额超额 — requestId: {}, username: {}", requestId, username);
                ErrorResponse error = ErrorResponse.of(ProxyErrorCode.QUOTA_EXCEEDED, requestId);
                error.writeTo(ctx, HttpResponseStatus.TOO_MANY_REQUESTS);
            }
        }
    }
}