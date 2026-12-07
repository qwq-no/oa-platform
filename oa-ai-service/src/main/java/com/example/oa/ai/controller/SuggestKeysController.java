package com.example.oa.ai.controller;

import com.example.oa.ai.client.DeepSeekClient;
import com.example.oa.ai.support.TokenBudget;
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
 * 字段键建议：把识别层"字典没命中"的标签交给模型，一次批量生成键。
 * <p>
 * 四条硬约束：
 * <ol>
 *   <li><b>只输出 JSON</b>，服务端强校验并清洗，不合规的条目直接丢弃；</li>
 *   <li>{@code confidence < 80} 的条目在本服务就丢弃，低置信度不透传给调用方（宁空不错）；</li>
 *   <li>未配置 Key 时返回空建议且不报错——识别链路必须能降级跑通；</li>
 *   <li>输出缺失时<b>只对缺失标签重试一次</b>（B36 起不再整批对半重试，避免 3 倍费用）。</li>
 * </ol>
 * 只给建议，不落库：字典由用户在界面上确认后写入。
 * <p>
 * 协议（B36 降本）：模型只回 {@code {"s":[[标签序号,"键",置信度]]}}，
 * 标签、中文名都由服务端按下标回填——旧协议每条要复述 label 与 labelZh，是输出大头。
 * <p>
 * 键语言（B36 放宽 {@code D-03}）：英文小驼峰（≤32）或纯中文（≤16 字）都接受，
 * 但必须<b>与标签不同</b>、批内不重复。
 */
@Slf4j
@RestController
@RequestMapping("/extract")
@RequiredArgsConstructor
public class SuggestKeysController {

    private static final int MAX_LABELS = 50;
    private static final int MIN_CONFIDENCE = 80;
    private static final int MAX_LABEL_ZH = 32;
    private static final int MAX_ZH_KEY = 16;

    /** 输出预算：每标签约 24 token（{@code [0,"vesselName",95]} 的紧凑写法），下限 400、上限 3000 */
    private static final int TOKENS_PER_LABEL = 24;

    /** 英文小驼峰：字母开头，只含字母数字，最长 32 */
    private static final Pattern EN_KEY = Pattern.compile("^[a-zA-Z][a-zA-Z0-9]{0,31}$");

    /** 中文键：纯汉字，最长 16 字（英文标签可以要中文键） */
    private static final Pattern ZH_KEY = Pattern.compile("^[\\u4e00-\\u9fa5]{1," + MAX_ZH_KEY + "}$");

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final String SYSTEM_PROMPT = """
            你是单证与表单字段命名助手。用户按序号给出标签（可能是表单项、章节标题或按钮），为每个标签生成一个字段键。
            规则：
            1. 键必须与标签不同语言：中文标签给英文小驼峰（字母开头，只含字母和数字，最长 32），
               英文标签给中文键（纯汉字，最长 16 字）或另一个合法英文键；
            2. 键不得与标签原文相同，批内不得重复，也不得与"已有键"重复；
            3. 置信度 0-100：常规直译给 85 以上；只有语义确实含糊（半个词、纯编号）才给低分；
            4. 只输出 JSON，不要解释文字，不要重复标签原文。
            输出格式（序号是输入里的序号，从 0 开始）：
            {"s":[[0,"vesselName",95],[1,"loadingPort",92]]}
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
            log.warn("未配置 DeepSeek API Key，跳过字段键建议（{} 个标签）", labels.size());
            return Result.success(new SuggestKeysResponse());
        }

        long start = System.currentTimeMillis();
        List<SuggestKeysResponse.Suggestion> suggestions =
                askMissing(labels, existingKeys(request));
        SuggestKeysResponse response = new SuggestKeysResponse();
        response.getSuggestions().addAll(suggestions);
        log.info("字段键建议：标签 {}，采纳 {}，耗时 {}ms", labels.size(),
                response.getSuggestions().size(), System.currentTimeMillis() - start);
        return Result.success(response);
    }

    /**
     * 第一次送全量；有缺失（没回、被清洗掉、JSON 坏掉）时<b>只把缺失标签</b>再送一次。
     * 两次预算都不低于下限，重试一次预算翻倍（封顶 3000），合计最多 2 次调用。
     */
    private List<SuggestKeysResponse.Suggestion> askMissing(List<String> labels, List<String> existingKeys) {
        Set<String> usedKeys = new LinkedHashSet<>();
        int budget = maxTokensFor(labels.size());
        AskResult first = askOnce(labels, existingKeys, budget, usedKeys);
        Map<Integer, SuggestKeysResponse.Suggestion> got = new LinkedHashMap<>(first.got());

        List<Integer> missing = new ArrayList<>();
        for (int i = 0; i < labels.size(); i++) {
            if (!got.containsKey(i)) {
                missing.add(i);
            }
        }
        // 只有"输出坏了"或"只回了一部分"才补一次；模型明确说没有（空数组）不再花钱
        boolean worthRetry = !first.parsedOk() || !first.got().isEmpty();
        if (!missing.isEmpty() && worthRetry) {
            List<String> subLabels = new ArrayList<>();
            for (Integer i : missing) {
                subLabels.add(labels.get(i));
            }
            int retryBudget = TokenBudget.doubled(budget);
            log.warn("字段键建议缺失 {} 个标签（{}），只对缺失项重试一次，max_tokens={}",
                    missing.size(), subLabels, retryBudget);
            AskResult second = askOnce(subLabels, existingKeys, retryBudget, usedKeys);
            for (Map.Entry<Integer, SuggestKeysResponse.Suggestion> e : second.got().entrySet()) {
                got.putIfAbsent(missing.get(e.getKey()), e.getValue());
            }
        }
        List<SuggestKeysResponse.Suggestion> out = new ArrayList<>();
        for (int i = 0; i < labels.size(); i++) {
            SuggestKeysResponse.Suggestion suggestion = got.get(i);
            if (suggestion != null) {
                out.add(suggestion);
            }
        }
        return out;
    }

    /** @param parsedOk 输出是否是一个完整的、可解析的 JSON（决定要不要补一次） */
    private record AskResult(Map<Integer, SuggestKeysResponse.Suggestion> got, boolean parsedOk) {
    }

    /** 一次调用 + 解析；任何异常都降级成"这一批没有建议"，绝不 500 */
    private AskResult askOnce(List<String> labels, List<String> existingKeys,
                              int maxTokens, Set<String> usedKeys) {
        String prompt = buildPrompt(labels, existingKeys);
        DeepSeekClient.ChatResult chat;
        try {
            chat = deepSeekClient.chat(SYSTEM_PROMPT, prompt, maxTokens);
        } catch (Exception e) {
            log.warn("字段键建议调用失败（{} 个标签），本批跳过: {}", labels.size(), e.getMessage());
            return new AskResult(new LinkedHashMap<>(), false);
        }
        try {
            Map<Integer, SuggestKeysResponse.Suggestion> got =
                    parseStrict(chat.content(), labels, usedKeys);
            log.info("字段键建议调用：标签 {}，采纳 {}，max_tokens={}，token {}/{}",
                    labels.size(), got.size(), maxTokens, chat.promptTokens(), chat.completionTokens());
            return new AskResult(got, true);
        } catch (Exception e) {
            log.warn("字段键建议输出无法解析（{} 个标签，max_tokens={}）: {}",
                    labels.size(), maxTokens, e.getMessage());
            return new AskResult(new LinkedHashMap<>(), false);
        }
    }

    /** 预算随标签数放大：1 个 → 400（下限），6 个 → 400，20 个 → 600，50 个 → 1320 */
    static int maxTokensFor(int labelCount) {
        return TokenBudget.clamp(TOKENS_PER_LABEL, labelCount);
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

    /** 序号化的标签表：模型只回序号，标签由服务端回填 */
    private String buildPrompt(List<String> labels, List<String> existingKeys) {
        StringBuilder sb = new StringBuilder("标签：\n");
        for (int i = 0; i < labels.size(); i++) {
            sb.append(i).append(". ").append(labels.get(i)).append('\n');
        }
        if (existingKeys != null && !existingKeys.isEmpty()) {
            sb.append("\n已有键（不要重复）：\n");
            existingKeys.stream().filter(k -> k != null && !k.isBlank()).limit(200)
                    .forEach(k -> sb.append("- ").append(k).append('\n'));
        }
        return sb.toString();
    }

    /**
     * 解析紧凑输出：{@code {"s":[[序号,"键",置信度]]}}。
     * <p>
     * 越界序号、编造标签、非法键、与标签同名的键、批内重复键、低置信度——一律丢弃并记日志。
     * JSON 本身坏掉（典型是输出被截断）时<b>抛异常</b>，让上层对缺失项重试。
     */
    private Map<Integer, SuggestKeysResponse.Suggestion> parseStrict(
            String content, List<String> labels, Set<String> usedKeys) {
        JsonNode root;
        try {
            root = MAPPER.readTree(content);
        } catch (Exception e) {
            throw new IllegalStateException("模型输出不是完整 JSON: " + e.getMessage(), e);
        }
        if (root == null || !root.isObject()) {
            throw new IllegalStateException("模型输出不是 JSON 对象");
        }
        JsonNode rows = root.path("s");
        if (!rows.isArray()) {
            // 合法对象却没有 s：当成"这批没有建议"，不算故障（重试也拿不到）
            log.info("字段键建议输出里没有 s 数组：{}", truncate(content, 200));
            return new LinkedHashMap<>();
        }
        Map<Integer, SuggestKeysResponse.Suggestion> out = new LinkedHashMap<>();
        List<String> dropped = new ArrayList<>();
        for (JsonNode row : rows) {
            if (!row.isArray() || row.size() < 3) {
                dropped.add(row.toString());
                continue;
            }
            int index = row.get(0).asInt(-1);
            String key = normalizeKey(row.get(1).asText(""), index >= 0 && index < labels.size()
                    ? labels.get(index) : null);
            int confidence = row.get(2).asInt(0);
            if (index < 0 || index >= labels.size()) {
                dropped.add("序号越界=" + index);
                continue;
            }
            if (confidence < MIN_CONFIDENCE) {
                dropped.add(labels.get(index) + "=置信度" + confidence);
                continue;
            }
            if (key == null) {
                dropped.add(labels.get(index) + "=键非法:" + row.get(1).asText(""));
                continue;
            }
            if (usedKeys.contains(key)) {
                dropped.add(labels.get(index) + "=键重复:" + key);
                continue;
            }
            String label = labels.get(index);
            SuggestKeysResponse.Suggestion suggestion = new SuggestKeysResponse.Suggestion();
            suggestion.setLabel(label);
            suggestion.setKeyEn(key);
            // 服务端自己规范化中文名：不再让模型复述一遍（旧的 labelZh 是输出大头之一）
            suggestion.setLabelZh(label.length() > MAX_LABEL_ZH ? label.substring(0, MAX_LABEL_ZH) : label);
            suggestion.setConfidence(confidence);
            usedKeys.add(key);
            out.putIfAbsent(index, suggestion);
        }
        if (!dropped.isEmpty()) {
            log.info("字段键建议清洗：丢弃 {} 条 {}", dropped.size(), dropped);
        }
        return out;
    }

    /**
     * 键校验（B36 放宽语言）：英文小驼峰或纯中文；英文统一首字母小写。
     * 与标签完全相同、非法字符、超长 → null。
     */
    static String normalizeKey(String raw, String label) {
        if (raw == null) {
            return null;
        }
        String key = raw.trim();
        if (EN_KEY.matcher(key).matches()) {
            key = Character.toLowerCase(key.charAt(0)) + key.substring(1);
        } else if (!ZH_KEY.matcher(key).matches()) {
            return null;
        }
        if (label != null && key.equals(label.trim())) {
            return null;
        }
        return key;
    }

    private static String truncate(String s, int max) {
        if (s == null) {
            return "";
        }
        String oneLine = s.replaceAll("\\s+", " ").trim();
        return oneLine.length() <= max ? oneLine : oneLine.substring(0, max) + "…";
    }

    /** 供健康检查确认 Key 是否就绪 */
    public boolean keyConfigured() {
        return deepSeekClient.configured();
    }
}
