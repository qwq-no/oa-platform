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
 * 四条硬约束：
 * <ol>
 *   <li><b>只输出 JSON</b>，服务端强校验并清洗，不合规的条目直接丢弃；</li>
 *   <li>{@code confidence < 80} 的条目在本服务就丢弃，低置信度不透传给调用方（宁空不错）；</li>
 *   <li>未配置 Key 时返回空建议且不报错——识别链路必须能降级跑通；</li>
 *   <li><b>输出被截断不许整批丢</b>：预算按标签数放大，解析失败再把该批对半重试一次（B23 返工）。</li>
 * </ol>
 * 只给建议，不落库：字典由用户在界面上确认后写入。
 * <p>
 * 口径变更（B23 返工）：<b>不产出别名</b>，只给 {@code labelZh} 与 {@code keyEn}。
 */
@Slf4j
@RestController
@RequestMapping("/extract")
@RequiredArgsConstructor
public class SuggestKeysController {

    private static final int MAX_LABELS = 50;
    private static final int MIN_CONFIDENCE = 80;
    private static final int MAX_LABEL_ZH = 32;

    /** 输出预算：小批量也要 1200；每条建议约 150 token 的 JSON，上限 6000 */
    private static final int MIN_MAX_TOKENS = 1200;
    private static final int MAX_MAX_TOKENS = 6000;
    private static final int TOKENS_PER_LABEL = 150;
    private static final int TOKENS_BASE = 200;

    /** 英文键：字母开头，只含字母数字，最长 32 */
    private static final Pattern KEY_PATTERN = Pattern.compile("^[a-zA-Z][a-zA-Z0-9]{0,31}$");

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final String SYSTEM_PROMPT = """
            你是单证与表单字段命名助手。用户会给出若干中文标签，它们可能是表单项、章节标题或界面按钮。
            任务：为每个标签生成英文键与规范化中文名。
            规则：
            1. 英文键用小驼峰：字母开头，只含字母和数字，最长 32 个字符，例如 contractNo、studentName；
               中文标签里的空格、标点、括号都不要带进键；
            2. 中文名是标签的去噪规范化写法，不超过 32 字；
            3. 每个标签都要给出英文键，章节标题与按钮也不例外
               （如 开题综述 → proposalReview、点击登陆 → clickLogin、客户端 信号传输层 → clientSignalLayer）；
            4. 置信度 0-100：常规直译就给 85 以上；只有语义确实含糊（比如半个词、纯编号）才给低分；
            5. 只输出 JSON，不要输出解释文字，也不要给别名。
            输出格式：
            {"suggestions":[{"label":"中文标签","keyEn":"英文键","labelZh":"规范化中文名","confidence":85}]}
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
        List<SuggestKeysResponse.Suggestion> suggestions =
                askWithSplit(labels, existingKeys(request), 0);
        SuggestKeysResponse response = new SuggestKeysResponse();
        response.getSuggestions().addAll(suggestions);
        log.info("英文键建议：标签 {}，采纳 {}，耗时 {}ms", labels.size(),
                response.getSuggestions().size(), System.currentTimeMillis() - start);
        return Result.success(response);
    }

    /**
     * 一次调用 → 解析；解析失败且本批多于 1 条时，对半再试一次（只重试一层，避免费用失控）。
     */
    private List<SuggestKeysResponse.Suggestion> askWithSplit(List<String> labels,
                                                              List<String> existingKeys,
                                                              int depth) {
        int maxTokens = maxTokensFor(labels.size());
        DeepSeekClient.ChatResult chat = deepSeekClient.chat(SYSTEM_PROMPT,
                buildPrompt(labels, existingKeys), maxTokens);
        try {
            List<SuggestKeysResponse.Suggestion> got = parseStrict(chat.content(), labels);
            log.info("英文键建议调用：标签 {}，采纳 {}，max_tokens={}，token {}/{}",
                    labels.size(), got.size(), maxTokens, chat.promptTokens(), chat.completionTokens());
            return got;
        } catch (Exception e) {
            if (depth == 0 && labels.size() > 1) {
                int mid = labels.size() / 2;
                log.warn("英文键建议输出无法解析（{} 个标签，max_tokens={}），对半重试：{}",
                        labels.size(), maxTokens, e.getMessage());
                List<SuggestKeysResponse.Suggestion> merged = new ArrayList<>(
                        askWithSplit(new ArrayList<>(labels.subList(0, mid)), existingKeys, depth + 1));
                merged.addAll(askWithSplit(
                        new ArrayList<>(labels.subList(mid, labels.size())), existingKeys, depth + 1));
                return dedupe(merged);
            }
            log.warn("英文键建议输出无法解析，放弃本批（{} 个标签）: {}", labels.size(), e.getMessage());
            return List.of();
        }
    }

    /** 预算随标签数放大：6 个 → 1200，22 个 → 3500，50 个 → 6000。 */
    static int maxTokensFor(int labelCount) {
        int tokens = TOKENS_BASE + TOKENS_PER_LABEL * Math.max(1, labelCount);
        return Math.min(MAX_MAX_TOKENS, Math.max(MIN_MAX_TOKENS, tokens));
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

    private List<String> existingKeys(SuggestKeysRequest request) {
        return request == null || request.getExistingKeys() == null
                ? List.of() : request.getExistingKeys();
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

    /**
     * 解析并清洗模型输出；任何不合规条目都丢弃，不采信模型给出的标签。
     * <p>
     * 与旧版的区别：JSON 本身坏掉（典型是输出被截断）时<b>抛异常</b>，
     * 让上层决定是否对半重试；"JSON 合法但没有可用条目"则正常返回空列表。
     */
    private List<SuggestKeysResponse.Suggestion> parseStrict(String content, List<String> labels) {
        JsonNode root;
        try {
            root = MAPPER.readTree(content);
        } catch (Exception e) {
            throw new IllegalStateException("模型输出不是完整 JSON: " + e.getMessage(), e);
        }
        if (root == null || !root.isObject()) {
            throw new IllegalStateException("模型输出不是 JSON 对象");
        }
        List<SuggestKeysResponse.Suggestion> result = new ArrayList<>();
        Set<String> allowed = new LinkedHashSet<>(labels);
        Map<String, SuggestKeysResponse.Suggestion> byLabel = new LinkedHashMap<>();
        Set<String> usedKeys = new LinkedHashSet<>();
        List<String> dropped = new ArrayList<>();
        for (JsonNode node : root.path("suggestions")) {
            String label = node.path("label").asText("").trim();
            int confidence = node.path("confidence").asInt(0);
            if (!allowed.contains(label)) {
                dropped.add(label + "=编造标签");
                continue;
            }
            if (confidence < MIN_CONFIDENCE) {
                dropped.add(label + "=置信度" + confidence);
                continue;
            }
            String keyEn = normalizeKey(node.path("keyEn").asText(""));
            if (keyEn == null) {
                dropped.add(label + "=键非法:" + node.path("keyEn").asText(""));
                continue;
            }
            if (usedKeys.contains(keyEn)) {
                dropped.add(label + "=键重复:" + keyEn);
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
            suggestion.setConfidence(confidence);
            byLabel.putIfAbsent(label, suggestion);
            usedKeys.add(keyEn);
        }
        if (!dropped.isEmpty()) {
            // 丢了多少、为什么丢：真实 Key 下这是判断"模型没给"还是"被规则挡了"的唯一依据
            log.info("英文键建议清洗：丢弃 {} 条 {}", dropped.size(), dropped);
        }
        result.addAll(byLabel.values());
        return result;
    }

    /** 对半重试合并时去重：同一个标签、同一个英文键都只留第一条 */
    private static List<SuggestKeysResponse.Suggestion> dedupe(
            List<SuggestKeysResponse.Suggestion> suggestions) {
        List<SuggestKeysResponse.Suggestion> out = new ArrayList<>();
        Set<String> labels = new LinkedHashSet<>();
        Set<String> keys = new LinkedHashSet<>();
        for (SuggestKeysResponse.Suggestion suggestion : suggestions) {
            if (labels.add(suggestion.getLabel()) && keys.add(suggestion.getKeyEn())) {
                out.add(suggestion);
            }
        }
        return out;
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

    /** 供健康检查确认 Key 是否就绪 */
    public boolean keyConfigured() {
        return deepSeekClient.configured();
    }
}
