package com.example.oa.ai.controller;

import com.example.oa.ai.client.DeepSeekClient;
import com.example.oa.common.dto.SuggestKeysRequest;
import com.example.oa.common.dto.SuggestKeysResponse;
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
import java.util.regex.Pattern;

/**
 * 英文键建议：把识别层"字典没命中"的中文标签交给模型，一次批量生成英文键。
 * <p>
 * 三条硬约束：
 * <ol>
 *   <li><b>只输出 JSON</b>，服务端强校验并清洗，不合规的条目直接丢弃；</li>
 *   <li>{@code confidence < 80} 的条目在本服务就丢弃，低置信度不透传给调用方（宁空不错）；</li>
 *   <li>未配置 Key 时返回空建议且不报错——识别链路必须能降级跑通。</li>
 * </ol>
 * 只给建议，不落库：字典由用户在界面上确认后写入。
 */
@Slf4j
@RestController
@RequestMapping("/extract")
@RequiredArgsConstructor
public class SuggestKeysController {

    private static final int MAX_LABELS = 50;
    private static final int MIN_CONFIDENCE = 80;
    private static final int MAX_LABEL_ZH = 32;
    private static final int MAX_ALIASES = 8;
    private static final int MAX_ALIAS_CHARS = 32;

    /** 英文键：字母开头，只含字母数字，最长 32 */
    private static final Pattern KEY_PATTERN = Pattern.compile("^[a-zA-Z][a-zA-Z0-9]{0,31}$");

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final String SYSTEM_PROMPT = """
            你是单证字段命名助手。用户会给出若干中文标签（表单项名称）。
            任务：为每个标签生成英文键、规范化中文名与别名。
            规则：
            1. 英文键用小驼峰：字母开头，只含字母和数字，例如 contractNo、studentName；
            2. 中文名是标签的去噪规范化写法，不超过 32 字；
            3. 别名是同一字段在单证里的其他叫法（中英文都可），最多 8 个，每个不超过 32 字；
            4. 置信度 0-100：没把握的给低分，不要硬猜；
            5. 只输出 JSON，不要输出解释文字。
            输出格式：
            {"suggestions":[{"label":"中文标签","keyEn":"英文键","labelZh":"规范化中文名","aliases":["别名"],"confidence":85}]}
            """;

    private final DeepSeekClient deepSeekClient;

    @PostMapping("/suggest-keys")
    public Result<SuggestKeysResponse> suggestKeys(@RequestBody SuggestKeysRequest request) {
        List<String> labels = cleanLabels(request);
        if (labels.isEmpty()) {
            throw new BusinessException("标签列表为空");
        }
        if (!deepSeekClient.configured()) {
            // 降级：没有 Key 不是错误，识别链路照常继续，只是没有键
            log.warn("未配置 DeepSeek API Key，跳过英文键建议（{} 个标签）", labels.size());
            return Result.success(new SuggestKeysResponse());
        }

        long start = System.currentTimeMillis();
        DeepSeekClient.ChatResult chat = deepSeekClient.chat(SYSTEM_PROMPT, buildPrompt(labels, request.getExistingKeys()));
        SuggestKeysResponse response = parse(chat.content(), labels);
        log.info("英文键建议：标签 {}，采纳 {}，token {}/{}，耗时 {}ms", labels.size(),
                response.getSuggestions().size(), chat.promptTokens(), chat.completionTokens(),
                System.currentTimeMillis() - start);
        return Result.success(response);
    }

    private List<String> cleanLabels(SuggestKeysRequest request) {
        if (request == null || request.getLabels() == null) {
            return List.of();
        }
        Set<String> unique = new LinkedHashSet<>();
        for (String label : request.getLabels()) {
            if (label != null && !label.isBlank()) {
                unique.add(label.trim());
            }
        }
        if (unique.size() > MAX_LABELS) {
            throw new BusinessException("标签过多（上限 " + MAX_LABELS + "），请分批");
        }
        return List.copyOf(unique);
    }

    private String buildPrompt(List<String> labels, List<String> existingKeys) {
        StringBuilder sb = new StringBuilder("待命名标签：\n");
        for (String label : labels) {
            sb.append("- ").append(label).append('\n');
        }
        if (existingKeys != null && !existingKeys.isEmpty()) {
            sb.append("\n已有字段键（不要重复）：\n");
            existingKeys.stream().filter(k -> k != null && !k.isBlank()).limit(200)
                    .forEach(k -> sb.append("- ").append(k).append('\n'));
        }
        return sb.toString();
    }

    /** 解析并清洗模型输出；任何不合规条目都丢弃，不采信模型给出的标签 */
    SuggestKeysResponse parse(String content, List<String> labels) {
        SuggestKeysResponse response = new SuggestKeysResponse();
        Set<String> allowed = new LinkedHashSet<>(labels);
        Map<String, SuggestKeysResponse.Suggestion> byLabel = new LinkedHashMap<>();
        Set<String> usedKeys = new LinkedHashSet<>();
        try {
            JsonNode root = MAPPER.readTree(content);
            if (root == null || !root.isObject()) {
                throw new IllegalStateException("模型输出不是 JSON 对象");
            }
            for (JsonNode node : root.path("suggestions")) {
                String label = node.path("label").asText("").trim();
                int confidence = node.path("confidence").asInt(0);
                if (!allowed.contains(label) || confidence < MIN_CONFIDENCE) {
                    continue;
                }
                String keyEn = normalizeKey(node.path("keyEn").asText(""));
                if (keyEn == null || usedKeys.contains(keyEn)) {
                    continue;
                }
                String labelZh = node.path("labelZh").asText("").trim();
                if (labelZh.isEmpty() || labelZh.length() > MAX_LABEL_ZH) {
                    labelZh = label.length() > MAX_LABEL_ZH ? label.substring(0, MAX_LABEL_ZH) : label;
                }
                SuggestKeysResponse.Suggestion suggestion = new SuggestKeysResponse.Suggestion();
                suggestion.setLabel(label);
                suggestion.setKeyEn(keyEn);
                suggestion.setLabelZh(labelZh);
                suggestion.setAliases(cleanAliases(node.path("aliases")));
                suggestion.setConfidence(confidence);
                byLabel.putIfAbsent(label, suggestion);
                usedKeys.add(keyEn);
            }
            response.getSuggestions().addAll(byLabel.values());
        } catch (Exception e) {
            // 模型输出不合法：返回空建议，让调用方走"没有键"的正常路径
            log.warn("英文键建议输出无法解析: {}", e.getMessage());
        }
        return response;
    }

    /** 小驼峰校验：非法返回 null；首字母统一改小写（与字典里的 contractNo 一致） */
    private static String normalizeKey(String raw) {
        if (raw == null) {
            return null;
        }
        String key = raw.trim();
        if (!KEY_PATTERN.matcher(key).matches()) {
            return null;
        }
        return Character.toLowerCase(key.charAt(0)) + key.substring(1);
    }

    private static List<String> cleanAliases(JsonNode aliases) {
        List<String> result = new ArrayList<>();
        if (aliases == null || !aliases.isArray()) {
            return result;
        }
        for (JsonNode node : aliases) {
            String alias = node.asText("").trim();
            if (alias.isEmpty() || alias.length() > MAX_ALIAS_CHARS) {
                continue;
            }
            if (!result.contains(alias)) {
                result.add(alias);
            }
            if (result.size() >= MAX_ALIASES) {
                break;
            }
        }
        return result;
    }

    /** 供健康检查确认 Key 是否就绪 */
    public boolean keyConfigured() {
        return deepSeekClient.configured();
    }
}
