package com.example.oa.ai.controller;

import com.example.oa.ai.client.DeepSeekClient;
import com.example.oa.common.dto.ExtractTextRequest;
import com.example.oa.common.dto.ExtractTextResponse;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.result.Result;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 文本摘录（B34）：从一段人写的文本里，按给定字段摘出值。
 * <p>
 * 三条硬约束：
 * <ol>
 *   <li><b>只许摘录，不许改写/推断</b>：返回值必须是原文的子串，否则在服务端丢弃；</li>
 *   <li>找不到就省略该字段，<b>不许编</b>；</li>
 *   <li>无 Key / 超时 / 输出坏掉 → 返回空列表 + {@code log.warn}，<b>不抛 500</b>（识别链路的规则层照常出结果）。</li>
 * </ol>
 * 业务层的"置信度 ≥ 60"、"推断要 ≥ 80 且标 inferred"由 business 判，这里只做格式与可定位性清洗。
 */
@Slf4j
@RestController
@RequestMapping("/extract")
@RequiredArgsConstructor
public class ExtractTextController {

    private static final int MAX_FIELDS = 50;
    private static final int MAX_TEXT = 8000;

    private static final int MIN_MAX_TOKENS = 3200;
    private static final int MAX_MAX_TOKENS = 6000;
    private static final int TOKENS_PER_FIELD = 200;
    private static final int TOKENS_BASE = 3000;

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final String SYSTEM_PROMPT = """
            你是单证信息摘录助手。用户给你一段原文和一组字段（字段键 key、中文标签 label、别名 synonyms）。
            任务：从原文里找出每个字段对应的值。
            规则：
            1. 只能摘录原文中**逐字出现**的片段，不许改写、缩写、补全、翻译或推断；
            2. 找不到就不要输出这个字段，绝对不许编造；
            3. 值只取"值本身"，不要把标签、冒号、单位备注一起带进来；
            4. evidence 必须是你摘这段值所在的原文片段（原样复制，可包含标签）；
            5. confidence 0-100：原文有明确标签且值紧跟其后给 90 以上；只有语义线索（如"28岁"推年龄）给 60-85；
            6. inferred：evidence 里出现该字段的标签/别名，或者出现"联系人/联系方式/地址"这类同义说法时填 false；
               完全没有标签线索、只能从上下文推断时才填 true（此时 confidence 不得超过 85）；
            7. 一个都找不到时也必须输出 {"items":[]}，不要输出空字符串；
            8. 只输出 JSON，不要解释文字。
            输出格式：
            {"items":[{"key":"字段键","value":"原文片段","confidence":92,"evidence":"原文里的那一小段","inferred":false}]}
            """;

    private final DeepSeekClient deepSeekClient;

    @PostMapping("/extract-text")
    public Result<ExtractTextResponse> extractText(@RequestBody ExtractTextRequest request) {
        String text = request == null ? null : request.getText();
        List<ExtractTextRequest.Field> fields = cleanFields(request);
        if (text == null || text.isBlank()) {
            throw new BusinessException("原文为空");
        }
        if (fields.isEmpty()) {
            throw new BusinessException("字段列表为空");
        }
        if (!deepSeekClient.configured()) {
            // 降级：没有 Key 不是错误，规则层的结果照常返回，只是没有 AI 补漏
            log.warn("未配置 DeepSeek API Key，跳文本摘录（{} 个字段）", fields.size());
            return Result.success(new ExtractTextResponse());
        }

        String source = text.length() > MAX_TEXT ? text.substring(0, MAX_TEXT) : text;
        int maxTokens = maxTokensFor(fields.size());
        ExtractTextResponse response = new ExtractTextResponse();
        String prompt = buildPrompt(source, fields);
        try {
            DeepSeekClient.ChatResult chat = deepSeekClient.chat(SYSTEM_PROMPT, prompt, maxTokens);
            List<ExtractTextResponse.Item> items;
            try {
                items = parseStrict(chat.content(), source, fields);
            } catch (Exception first) {
                // 实测偶发"content 为空"（推理型模型把预算全花在 reasoning 上，finish_reason=length）：
                // 原样重试一次并把预算提到上限，只重试一次，避免把一次异常放大成多次费用
                int retryTokens = Math.min(MAX_MAX_TOKENS, Math.max(maxTokens * 2, MIN_MAX_TOKENS));
                log.warn("文本摘录输出无法解析（{}），用 max_tokens={} 重试一次: {}",
                        truncate(chat.content(), 200), retryTokens, first.getMessage());
                DeepSeekClient.ChatResult retry =
                        deepSeekClient.chat(SYSTEM_PROMPT, prompt, retryTokens);
                items = parseStrict(retry.content(), source, fields);
                chat = retry;
            }
            response.getItems().addAll(items);
            log.info("文本摘录：字段 {}，采纳 {}，max_tokens={}，token {}/{}",
                    fields.size(), items.size(), maxTokens, chat.promptTokens(), chat.completionTokens());
        } catch (Exception e) {
            // 模型不可用/输出坏掉都不许影响规则层：整页降级为空
            log.warn("文本摘录失败，返回空结果（{} 个字段）: {}", fields.size(), e.getMessage());
        }
        return Result.success(response);
    }

    /**
     * 输出预算随字段数放大：实测推理型模型会先花 1000–1700 个 reasoning token，
     * 1200 的预算下 content 直接为空（finish_reason=length），所以下限抬到 3200。
     */
    static int maxTokensFor(int fieldCount) {
        int tokens = TOKENS_BASE + TOKENS_PER_FIELD * Math.max(1, fieldCount);
        return Math.min(MAX_MAX_TOKENS, Math.max(MIN_MAX_TOKENS, tokens));
    }

    private List<ExtractTextRequest.Field> cleanFields(ExtractTextRequest request) {
        if (request == null || request.getFields() == null) {
            return List.of();
        }
        List<ExtractTextRequest.Field> out = new ArrayList<>();
        Set<String> keys = new LinkedHashSet<>();
        for (ExtractTextRequest.Field f : request.getFields()) {
            if (f == null || f.getKey() == null || f.getKey().isBlank()) {
                continue;
            }
            if (f.getLabel() == null || f.getLabel().isBlank()) {
                continue;
            }
            if (!keys.add(f.getKey().trim())) {
                continue;
            }
            f.setKey(f.getKey().trim());
            f.setLabel(f.getLabel().trim());
            out.add(f);
        }
        if (out.size() > MAX_FIELDS) {
            throw new BusinessException("字段过多（上限 " + MAX_FIELDS + "），请分批");
        }
        return out;
    }

    private String buildPrompt(String text, List<ExtractTextRequest.Field> fields) {
        StringBuilder sb = new StringBuilder("字段：\n");
        for (ExtractTextRequest.Field f : fields) {
            sb.append("- key=").append(f.getKey()).append(" label=").append(f.getLabel());
            if (f.getSynonyms() != null && !f.getSynonyms().isEmpty()) {
                sb.append(" synonyms=").append(String.join("/", f.getSynonyms()));
            }
            sb.append('\n');
        }
        sb.append("\n原文：\n<<<\n").append(text).append("\n>>>\n");
        return sb.toString();
    }

    /**
     * 严格解析：键必须是请求里的、值必须能在原文里定位、同一键只留第一条。
     * JSON 本身坏掉时直接抛，由上层统一降级（这里不做对半重试——摘录是按字段独立的，
     * 分两半反而会让"被截断的那一半字段"整片丢失）。
     */
    private List<ExtractTextResponse.Item> parseStrict(String content, String text,
                                                       List<ExtractTextRequest.Field> fields) throws Exception {
        JsonNode root = MAPPER.readTree(content);
        if (root == null || !root.isObject()) {
            throw new IllegalStateException("模型输出不是 JSON 对象");
        }
        Map<String, String> labelOf = new LinkedHashMap<>();
        for (ExtractTextRequest.Field f : fields) {
            labelOf.put(f.getKey(), f.getLabel());
        }
        String flat = flatten(text);
        List<ExtractTextResponse.Item> out = new ArrayList<>();
        Set<String> used = new LinkedHashSet<>();
        List<String> dropped = new ArrayList<>();
        for (JsonNode node : root.path("items")) {
            String key = node.path("key").asText("").trim();
            if (!labelOf.containsKey(key)) {
                dropped.add(key + "=编造字段");
                continue;
            }
            if (!used.add(key)) {
                dropped.add(key + "=重复");
                continue;
            }
            String value = node.path("value").asText("").trim();
            if (value.isEmpty()) {
                dropped.add(key + "=空值");
                continue;
            }
            // 数值可能是原文里带单位的（"28岁"），摘录允许子串；但纯改写/编造必须挡住
            if (!flatten(value).isEmpty() && !flat.contains(flatten(value))) {
                dropped.add(key + "=值不在原文:" + value);
                continue;
            }
            ExtractTextResponse.Item item = new ExtractTextResponse.Item();
            item.setKey(key);
            item.setValue(value);
            item.setConfidence(node.path("confidence").asInt(0));
            item.setEvidence(node.path("evidence").asText("").trim());
            JsonNode inferred = node.path("inferred");
            item.setInferred(inferred.isBoolean() ? inferred.asBoolean() : null);
            out.add(item);
        }
        if (!dropped.isEmpty()) {
            log.info("文本摘录清洗：丢弃 {} 条 {}", dropped.size(), dropped);
        }
        return out;
    }

    /** 去掉所有空白后再比较：原文换行/缩进与模型复制出来的片段常有细微差别 */
    private static String flatten(String s) {
        if (s == null) {
            return "";
        }
        return s.replaceAll("\\s+", "");
    }

    private static String truncate(String s, int max) {
        if (s == null) {
            return "";
        }
        String oneLine = s.replaceAll("\\s+", " ").trim();
        return oneLine.length() <= max ? oneLine : oneLine.substring(0, max) + "…";
    }
}
