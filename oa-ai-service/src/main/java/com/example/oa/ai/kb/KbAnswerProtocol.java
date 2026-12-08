package com.example.oa.ai.kb;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 生成输出协议（B48），两种形态：
 * <ul>
 *   <li><b>非流式</b>：JSON {@code {"analysis","answer","citations":[chunkId],"refused"}}；</li>
 *   <li><b>流式</b>：纯文本，引用用 {@code [n]} 标注（n 是材料编号），由 {@link #citationsFromMarkers}
 *       换算回 chunkId——流式下模型吐的是半截 JSON，没法边流边解析，只能换成"人能读、机器也能抽"的标注。</li>
 * </ul>
 * 两种形态都不做引用真伪校验（那是 business 的事）：这里只把模型给的东西结构化。
 */
public final class KbAnswerProtocol {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** {@code [12]}——上限三位，避免把正文里的年份方括号当引用 */
    private static final Pattern MARKER = Pattern.compile("\\[(\\d{1,3})]");

    public record Answer(String analysis, String answer, List<Long> citations, boolean refused) {
    }

    private KbAnswerProtocol() {
    }

    /**
     * 非流式解析。
     *
     * @throws IllegalArgumentException 输出不是 JSON 对象（上层包成 PARSE_ERROR）
     */
    public static Answer parse(String content) {
        JsonNode root;
        try {
            root = MAPPER.readTree(content);
        } catch (Exception e) {
            throw new IllegalArgumentException("模型输出不是完整 JSON: " + e.getMessage(), e);
        }
        if (root == null || !root.isObject()) {
            throw new IllegalArgumentException("模型输出不是 JSON 对象");
        }
        String answer = root.path("answer").asText("");
        List<Long> citations = new ArrayList<>();
        JsonNode arr = root.path("citations");
        if (arr.isArray()) {
            for (JsonNode node : arr) {
                long id = node.isTextual() ? parseLong(node.asText("")) : node.asLong(Long.MIN_VALUE);
                if (id != Long.MIN_VALUE && id > 0 && !citations.contains(id)) {
                    citations.add(id);
                }
            }
        }
        // answer 为空一律视为拒答：模型说 refused=false 也没用，没正文就是没答
        boolean refused = root.path("refused").asBoolean(false) || answer.isBlank();
        if (refused) {
            answer = "";
        }
        return new Answer(root.path("analysis").asText(""), answer, citations, refused);
    }

    /**
     * 从流式正文里抽 {@code [n]}，按材料编号换回 chunkId（去重保序）。
     * 越界编号直接丢：模型偶尔会把材料编号写错，宁可少一个引用也不要错一个。
     */
    public static List<Long> citationsFromMarkers(String text, List<Long> indexToChunkId) {
        if (text == null || text.isEmpty()) {
            return List.of();
        }
        Set<Long> out = new LinkedHashSet<>();
        Matcher matcher = MARKER.matcher(text);
        while (matcher.find()) {
            int number = Integer.parseInt(matcher.group(1));
            if (number >= 1 && number <= indexToChunkId.size()) {
                Long chunkId = indexToChunkId.get(number - 1);
                if (chunkId != null) {
                    out.add(chunkId);
                }
            }
        }
        return new ArrayList<>(out);
    }

    private static long parseLong(String raw) {
        try {
            return Long.parseLong(raw.trim());
        } catch (Exception e) {
            return Long.MIN_VALUE;
        }
    }
}
