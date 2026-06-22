package com.example.server;

import com.example.pojo.Usage;
import com.example.pojo.enums.ApiFormat;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.netty.buffer.ByteBuf;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.nio.charset.StandardCharsets;

/**
 * @author 19146
 * @since 2026/6/21 16:48
 */
@Slf4j
@RequiredArgsConstructor
public class UsageSniffer {


    private static final ObjectMapper MAPPER = new ObjectMapper();

    /**
     * SSE 帧分隔符
     */
    private static final String SSE_DELIMITER = "\n\n";

    /**
     * 部分帧缓冲区（跨 chunk 的未完成帧）
     */
    private final StringBuilder partialFrame = new StringBuilder();

    /**
     * 解析出的 Usage
     */
    @Getter
    private volatile Usage usage = Usage.EMPTY;

    /**
     * API 格式（决定解析策略）
     */
    private final ApiFormat format;

    /**
     * 喂入新到达的 SSE chunk
     *
     * @param buf ByteBuf（只读，不做 release）
     */
    public void feed(ByteBuf buf) {
        // 读取 chunk 内容
        String chunk = buf.toString(StandardCharsets.UTF_8);
        partialFrame.append(chunk);

        // 尝试切出完整帧
        String buffer = partialFrame.toString();
        int lastDelimiter = buffer.lastIndexOf(SSE_DELIMITER);

        if (lastDelimiter < 0) {
            // 没有完整帧，等待更多数据
            return;
        }

        // 提取所有完整帧
        String completeData = buffer.substring(0, lastDelimiter + 2);
        // 保留未完成帧
        partialFrame.setLength(0);
        partialFrame.append(buffer.substring(lastDelimiter + 2));

        // 按 \n\n 切分并解析
        String[] frames = completeData.split(SSE_DELIMITER);
        for (String frame : frames) {
            if (frame.isBlank()) continue;
            parseSSEFrame(frame);
        }
    }


    /**
     * 解析单个 SSE 帧
     */
    private void parseSSEFrame(String frame) {
        try {
            // SSE 帧格式: "data: {json}" 或 "event: message_delta\ndata: {json}"
            String[] lines = frame.split("\n");
            String eventType = "";
            String dataContent = null;

            for (String line : lines) {
                if (line.startsWith("event:")) {
                    eventType = line.substring(6).trim();
                } else if (line.startsWith("data:")) {
                    dataContent = line.substring(5).trim();
                }
            }

            if (dataContent == null || dataContent.isBlank()) {
                return;
            }

            // 排除 [DONE] 标记
            if ("[DONE]".equals(dataContent)) {
                return;
            }

            JsonNode root = MAPPER.readTree(dataContent);

            if (format == ApiFormat.OPENAI) {
                parseOpenAIUsage(root);
            } else {
                parseAnthropicUsage(eventType, root);
            }
        } catch (Exception e) {
            // 解析失败不影响 SSE 流，静默处理
        }
    }

    /**
     * 解析 OpenAI SSE usage
     * <p>
     * OpenAI 在流式末尾的 data: 帧中包含 usage 对象：
     * {"usage": {"prompt_tokens": N, "completion_tokens": M, "total_tokens": T}}
     */
    private void parseOpenAIUsage(JsonNode root) {
        JsonNode usageNode = root.get("usage");
        if (usageNode != null) {
            long promptTokens = usageNode.has("prompt_tokens") ? usageNode.get("prompt_tokens").asLong() : 0;
            long completionTokens = usageNode.has("completion_tokens") ? usageNode.get("completion_tokens").asLong() : 0;
//            usage = new Usage(promptTokens, completionTokens);
            log.debug("OpenAI usage 已捕获: input={}, output={}", promptTokens, completionTokens);
        }
    }

    /**
     * 解析 Anthropic SSE usage
     * <p>
     * Anthropic 的 usage 分布在两个事件中：
     * - message_start: {"message": {"usage": {"input_tokens": N}}}
     * - message_delta: {"usage": {"output_tokens": M}}
     */
    private void parseAnthropicUsage(String eventType, JsonNode root) {
        long inputTokens = usage.inputTokens();
        long outputTokens = usage.outputTokens();

        if ("message_start".equals(eventType)) {
            // 提取 input_tokens
            JsonNode message = root.get("message");
            if (message != null) {
                JsonNode usageNode = message.get("usage");
                if (usageNode != null && usageNode.has("input_tokens")) {
                    inputTokens = usageNode.get("input_tokens").asLong();
                }
            }
        } else if ("message_delta".equals(eventType)) {
            // 提取 output_tokens
            JsonNode usageNode = root.get("usage");
            if (usageNode != null && usageNode.has("output_tokens")) {
                outputTokens = usageNode.get("output_tokens").asLong();
            }
        }

//        usage = new Usage(inputTokens, outputTokens);
    }

}