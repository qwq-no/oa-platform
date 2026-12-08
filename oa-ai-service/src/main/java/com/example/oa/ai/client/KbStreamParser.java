package com.example.oa.ai.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 上游 SSE 行的解析（B48）。
 * <p>
 * 独立成类的唯一理由是可测：流式链路的三种故障（首包不是 SSE、行被截断、上游直接给 HTML 错误页）
 * 都发生在这里，用真实 Key 复现不了，只能喂固定文本。
 * <p>
 * 只认 {@code data:} 行：
 * <ul>
 *   <li>{@code data: [DONE]} → {@code done=true}；</li>
 *   <li>其余空行、{@code :comment}、{@code event:}/{@code id:}/{@code retry:} → {@code null}（跳过）；</li>
 *   <li>JSON 解析失败 → 抛 {@link IllegalArgumentException}，由调用方包成 PARSE_ERROR。</li>
 * </ul>
 * 一个 chunk 通常只有 {@code delta.content}，推理型模型还会先给 {@code delta.reasoning_content}，
 * 末尾那个 {@code finish_reason} 与 {@code usage} 只在最后一两个 chunk 里出现，所以都允许为空。
 */
public final class KbStreamParser {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    public record Parsed(boolean done,
                         String reasoning,
                         String content,
                         String finishReason,
                         DeepSeekClient.Usage usage) {
    }

    private KbStreamParser() {
    }

    /** @return null 表示这一行不是数据行（空行 / 注释 / 其它 SSE 字段） */
    public static Parsed parse(String line) {
        if (line == null) {
            return null;
        }
        String trimmed = line.trim();
        if (trimmed.isEmpty() || trimmed.startsWith(":") || !trimmed.startsWith("data:")) {
            return null;
        }
        String data = trimmed.substring("data:".length()).trim();
        if (data.isEmpty()) {
            return null;
        }
        if ("[DONE]".equals(data)) {
            return new Parsed(true, "", "", "", null);
        }
        JsonNode root;
        try {
            root = MAPPER.readTree(data);
        } catch (Exception e) {
            throw new IllegalArgumentException("不是合法 JSON: " + e.getMessage(), e);
        }
        JsonNode choice = root.path("choices").path(0);
        JsonNode delta = choice.path("delta");
        return new Parsed(false,
                delta.path("reasoning_content").asText(""),
                delta.path("content").asText(""),
                choice.path("finish_reason").asText(""),
                root.path("usage").isObject() ? DeepSeekClient.usageOf(root) : null);
    }
}
