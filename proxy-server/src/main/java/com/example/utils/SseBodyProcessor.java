package com.example.utils;

import com.example.pojo.enums.ApiFormat;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.experimental.UtilityClass;

import java.nio.charset.StandardCharsets;

/**
 * SSE 响应体处理器 — 将 SSE 流式原始帧转换为非流式格式的干净响应 JSON
 * <p>
 * 用途：审计日志中存储的响应体应可读且紧凑，而非原始 SSE 帧的重复堆叠。
 * <p>
 * OpenAI SSE → 合并为单条 chat.completion 响应：
 * { "id": "...", "object": "chat.completion", "model": "...",
 * "choices": [{ "index": 0, "message": { "role": "assistant", "content": "全文" },
 * "finish_reason": "stop" }],
 * "usage": { "prompt_tokens": N, "completion_tokens": M, "total_tokens": T } }
 * <p>
 * Anthropic SSE → 合并为单条 message 响应：
 * { "id": "...", "type": "message", "role": "assistant",
 * "content": [{ "type": "text", "text": "全文" }],
 * "stop_reason": "end_turn",
 * "usage": { "input_tokens": N, "output_tokens": M } }
 *
 * @author 19146
 * @since 2026/6/21 21:53
 */
@UtilityClass
public class SseBodyProcessor {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /**
     * SSE 帧分隔符
     */
    private static final String SSE_DELIMITER = "\n\n";

    /**
     * 处理响应体：如果是 SSE 流式响应，合并为干净的非流式格式；否则原样返回。
     *
     * @param rawBody  原始累积响应体字节
     * @param format   API 格式（OPENAI / ANTHROPIC）
     * @param isStream 是否流式响应
     * @return 处理后的响应体字符串
     */
    public static String process(byte[] rawBody, ApiFormat format, boolean isStream) {
        if (rawBody == null || rawBody.length == 0) {
            return "";
        }
        if (!isStream || format == null) {
            return new String(rawBody, StandardCharsets.UTF_8);
        }

        String raw = new String(rawBody, StandardCharsets.UTF_8);
        try {
            return switch (format) {
                case OPENAI -> mergeOpenAISse(raw);
                case ANTHROPIC -> mergeAnthropicSse(raw);
            };
        } catch (Exception e) {
            // 处理失败时返回原始数据前 1KB，避免静默丢失
            int safeLen = Math.min(raw.length(), 1024);
            return raw.substring(0, safeLen);
        }
    }

    // ==================== OpenAI SSE 合并 ====================

    /**
     * 将 OpenAI SSE 流合并为单条 chat.completion 格式 JSON
     */
    static String mergeOpenAISse(String raw) {
        String[] frames = splitFrames(raw);

        ObjectNode result = MAPPER.createObjectNode();
        result.put("object", "chat.completion");
        ArrayNode choices = MAPPER.createArrayNode();
        ObjectNode choice = MAPPER.createObjectNode();
        choice.put("index", 0);
        ObjectNode message = MAPPER.createObjectNode();
        StringBuilder contentBuilder = new StringBuilder();
        String finishReason = null;

        for (String frame : frames) {
            String dataContent = extractDataContent(frame);
            if (dataContent == null || "[DONE]".equals(dataContent)) {
                continue;
            }
            try {
                JsonNode root = MAPPER.readTree(dataContent);

                // 提取顶层字段（从任意一帧取即可）
                if (!result.has("id") && root.has("id")) {
                    result.put("id", root.get("id").asText());
                }
                if (!result.has("model") && root.has("model")) {
                    result.put("model", root.get("model").asText());
                }
                if (!result.has("created") && root.has("created")) {
                    result.put("created", root.get("created").asLong());
                }

                // 提取 choices delta
                JsonNode choicesNode = root.get("choices");
                if (choicesNode != null && choicesNode.isArray() && choicesNode.size() > 0) {
                    JsonNode firstChoice = choicesNode.get(0);
                    JsonNode delta = firstChoice.get("delta");
                    if (delta != null) {
                        if (delta.has("role")) {
                            message.put("role", delta.get("role").asText());
                        }
                        if (delta.has("content") && !delta.get("content").isNull()) {
                            contentBuilder.append(delta.get("content").asText());
                        }
                    }
                    if (firstChoice.has("finish_reason") && !firstChoice.get("finish_reason").isNull()) {
                        finishReason = firstChoice.get("finish_reason").asText();
                    }
                }

                // 提取 usage（流末尾帧）
                if (root.has("usage")) {
                    JsonNode usageNode = root.get("usage");
                    ObjectNode usage = MAPPER.createObjectNode();
                    if (usageNode.has("prompt_tokens")) {
                        usage.put("prompt_tokens", usageNode.get("prompt_tokens").asLong());
                    }
                    if (usageNode.has("completion_tokens")) {
                        usage.put("completion_tokens", usageNode.get("completion_tokens").asLong());
                    }
                    if (usageNode.has("total_tokens")) {
                        usage.put("total_tokens", usageNode.get("total_tokens").asLong());
                    }
                    result.set("usage", usage);
                }
            } catch (Exception ignored) {
                // 跳过无法解析的帧
            }
        }

        message.put("content", contentBuilder.toString());
        choice.set("message", message);
        if (finishReason != null) {
            choice.put("finish_reason", finishReason);
        }
        choices.add(choice);
        result.set("choices", choices);

        return result.toString();
    }

    // ==================== Anthropic SSE 合并 ====================

    /**
     * 将 Anthropic SSE 流合并为单条 message 格式 JSON
     * <p>
     * 支持多 content block：thinking（推理过程）、text（最终回复）、tool_use 等。
     * <p>
     * SSE 事件顺序示例：
     * message_start → content_block_start(thinking) → content_block_delta(thinking)
     * → content_block_start(text) → content_block_delta(text) → message_delta
     */
    static String mergeAnthropicSse(String raw) {
        String[] frames = splitFrames(raw);

        ObjectNode result = MAPPER.createObjectNode();
        result.put("type", "message");
        result.put("role", "assistant");
        ArrayNode content = MAPPER.createArrayNode();
        ObjectNode usage = MAPPER.createObjectNode();
        boolean hasUsage = false;

        // 当前正在构建的 content block（支持多 block）
        ObjectNode currentBlock = null;
        StringBuilder currentText = new StringBuilder();
        String currentBlockType = null;

        for (String frame : frames) {
            String eventType = extractEventType(frame);
            String dataContent = extractDataContent(frame);
            if (dataContent == null || "[DONE]".equals(dataContent)) {
                continue;
            }
            try {
                JsonNode root = MAPPER.readTree(dataContent);

                switch (eventType) {
                    case "message_start" -> {
                        JsonNode message = root.get("message");
                        if (message != null) {
                            if (message.has("id")) {
                                result.put("id", message.get("id").asText());
                            }
                            if (message.has("model")) {
                                result.put("model", message.get("model").asText());
                            }
                            JsonNode msgUsage = message.get("usage");
                            if (msgUsage != null && msgUsage.has("input_tokens")) {
                                usage.put("input_tokens", msgUsage.get("input_tokens").asLong());
                                hasUsage = true;
                            }
                        }
                    }
                    case "content_block_start" -> {
                        // 上一个 block 结束，flush 到 content 数组
                        flushBlock(currentBlock, currentBlockType, currentText, content);

                        JsonNode contentBlock = root.get("content_block");
                        if (contentBlock != null && contentBlock.has("type")) {
                            currentBlockType = contentBlock.get("type").asText();
                            currentBlock = MAPPER.createObjectNode();
                            currentBlock.put("type", currentBlockType);
                            currentText = new StringBuilder();
                        }
                    }
                    case "content_block_delta" -> {
                        JsonNode delta = root.get("delta");
                        if (delta != null) {
                            // 从 content_block_start 取 block type（而非 delta type）
                            if (currentBlockType == null && delta.has("type")) {
                                // 兜底：部分厂商可能不发 content_block_start，此时从 delta type 推导
                                String dt = delta.get("type").asText();
                                currentBlockType = toContentBlockType(dt);
                                currentBlock = MAPPER.createObjectNode();
                                currentBlock.put("type", currentBlockType);
                            }
                            // 按 block 类型提取对应字段
                            appendDeltaContent(delta, currentBlockType, currentText);
                        }
                    }
                    case "message_delta" -> {
                        JsonNode delta = root.get("delta");
                        if (delta != null && delta.has("stop_reason")) {
                            result.put("stop_reason", delta.get("stop_reason").asText());
                        }
                        JsonNode deltaUsage = root.get("usage");
                        if (deltaUsage != null && deltaUsage.has("output_tokens")) {
                            usage.put("output_tokens", deltaUsage.get("output_tokens").asLong());
                            hasUsage = true;
                        }
                    }
                    default -> {
                        // 兼容无 event 行的 Anthropic 事件
                    }
                }
            } catch (Exception ignored) {
                // 跳过无法解析的帧
            }
        }

        // flush 最后一个 block
        flushBlock(currentBlock, currentBlockType, currentText, content);

        result.set("content", content);
        if (hasUsage) {
            result.set("usage", usage);
        }

        return result.toString();
    }

    /**
     * 将 delta type（如 "text_delta", "thinking_delta"）转为 content block type（如 "text", "thinking"）
     */
    private static String toContentBlockType(String deltaType) {
        if (deltaType == null) return "text";
        return deltaType.replace("_delta", "");
    }

    /**
     * 从 delta JSON 中提取文本内容追加到 StringBuilder
     */
    private static void appendDeltaContent(JsonNode delta, String blockType, StringBuilder sb) {
        if (delta == null || blockType == null) return;
        switch (blockType) {
            case "text" -> {
                if (delta.has("text")) {
                    sb.append(delta.get("text").asText());
                }
            }
            case "thinking" -> {
                if (delta.has("thinking")) {
                    sb.append(delta.get("thinking").asText());
                }
            }
            case "redacted_thinking" -> {
                if (delta.has("data")) {
                    sb.append(delta.get("data").asText());
                }
            }
            default -> {
                // tool_use / input_json_delta 等其他类型，尝试 text/thinking 字段
                if (delta.has("text")) {
                    sb.append(delta.get("text").asText());
                } else if (delta.has("thinking")) {
                    sb.append(delta.get("thinking").asText());
                }
            }
        }
    }

    /**
     * 将当前完成的 content block 加入 content 数组
     */
    private static void flushBlock(ObjectNode block, String blockType,
                                   StringBuilder text, ArrayNode content) {
        if (block == null || blockType == null) return;
        if (text.isEmpty() && !"text".equals(blockType) && !"thinking".equals(blockType)) {
            return;  // 空 block 且非文本类型，跳过
        }
        switch (blockType) {
            case "text" -> block.put("text", text.toString());
            case "thinking" -> block.put("thinking", text.toString());
            case "redacted_thinking" -> block.put("data", text.toString());
            default -> block.put("text", text.toString());  // 兜底
        }
        content.add(block);
    }

    // ==================== SSE 解析辅助 ====================

    /**
     * 按 \n\n 切分 SSE 帧
     */
    private static String[] splitFrames(String raw) {
        return raw.split(SSE_DELIMITER);
    }

    /**
     * 从单个 SSE 帧中提取 data: 行内容
     * <p>
     * 帧格式示例：
     * "data: {"key":"value"}"
     * "event: message_start\ndata: {"key":"value"}"
     */
    private static String extractDataContent(String frame) {
        if (frame.isBlank()) return null;
        String[] lines = frame.split("\n");
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.startsWith("data:")) {
                return trimmed.substring(5).trim();
            }
        }
        return null;
    }

    /**
     * 从单个 SSE 帧中提取 event: 行内容
     */
    private static String extractEventType(String frame) {
        if (frame.isBlank()) return "";
        String[] lines = frame.split("\n");
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.startsWith("event:")) {
                return trimmed.substring(6).trim();
            }
        }
        return "";
    }
}