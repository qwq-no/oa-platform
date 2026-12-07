package com.example.oa.ai.controller;

import com.example.oa.ai.client.DeepSeekClient;
import com.example.oa.ai.support.TokenBudget;
import com.example.oa.common.dto.MatchRequest;
import com.example.oa.common.dto.MatchResponse;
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
import java.util.stream.Collectors;

/**
 * 语义配对：把"规则层没匹配上的字段"和"候选片段"交给模型做语义等价判断。
 * <p>
 * 成本控制：
 * <ul>
 *   <li>整篇文档只发一次请求（不是每字段一次）；</li>
 *   <li>候选条数与字段数都有上限，超出直接拒绝；</li>
 *   <li>结果由调用方落库，同一幂等键不会重复调用。</li>
 * </ul>
 * 防编造：模型只能返回序号，{@code quote} 由服务端从候选原文回填。
 * <p>
 * 协议（B36 降本）：{@code {"m":[[字段序号,候选序号,置信度]]}}；未出现的字段即"未识别"，
 * 不再要求模型把 {@code unrecognized} 抄一遍（那部分输出以前占了一半）。
 * 置信度低于 {@value #MIN_CONFIDENCE} 同样算未识别。
 */
@Slf4j
@RestController
@RequestMapping("/extract")
@RequiredArgsConstructor
public class MatchController {

    private static final int MAX_FIELDS = 40;
    private static final int MAX_CANDIDATES = 60;
    private static final int MAX_CANDIDATE_CHARS = 200;

    /** 低于这个置信度的配对不采信，进 unrecognized（B36 起硬门槛） */
    private static final double MIN_CONFIDENCE = 0.6;

    /** 输出预算：每字段约 20 token（{@code [0,2,0.9]}） */
    private static final int TOKENS_PER_FIELD = 20;

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final String SYSTEM_PROMPT = """
            你是单证字段抽取助手。用户给出待填字段与候选片段，两者都用序号表示。
            任务：判断每个字段对应哪一个候选片段。
            规则：
            1. 只能选给出的候选，禁止编造候选之外的内容；
            2. 候选是"标签：值"形式时，取"值"部分对应的候选；
            3. 没有把握（置信度低于 0.6）的字段就不要输出，服务端会按未识别处理；
            4. 只输出 JSON，不要输出解释文字，不要重复字段名与原文。
            输出格式（字段序号、候选序号都从 0 开始；置信度 0.0-1.0）：
            {"m":[[0,2,0.9],[1,0,0.8]]}
            """;

    private final DeepSeekClient deepSeekClient;

    @PostMapping("/match")
    public Result<MatchResponse> match(@RequestBody MatchRequest request) {
        validate(request);
        long start = System.currentTimeMillis();

        int budget = maxTokensFor(request.getFields().size());
        MatchResponse response = new MatchResponse();
        callOnce(request, allIndexes(request), budget, response);
        int matchedAfterFirst = response.getMatches().size();

        Set<Integer> missing = new LinkedHashSet<>();
        for (int i = 0; i < request.getFields().size(); i++) {
            String key = request.getFields().get(i).getKey();
            boolean matched = response.getMatches().stream().anyMatch(m -> m.getField().equals(key));
            if (!matched) {
                missing.add(i);
            }
        }
        // 只有"输出坏了"或"只配上一部分"才补一次；模型明确说都没配上（空数组）不再花钱
        if (!missing.isEmpty() && (!response.isOk() || matchedAfterFirst > 0)) {
            // 只把没配上的字段再送一次（候选不动），合计最多 2 次调用
            int retryBudget = TokenBudget.doubled(budget);
            log.info("语义配对缺失 {} 个字段，只对缺失项重试一次，max_tokens={}", missing.size(), retryBudget);
            callOnce(request, new ArrayList<>(missing), retryBudget, response);
        }

        response.setCostMs(System.currentTimeMillis() - start);
        response.getUnrecognized().clear();
        Set<String> matchedFields = response.getMatches().stream()
                .map(MatchResponse.Match::getField).collect(Collectors.toCollection(LinkedHashSet::new));
        for (MatchRequest.FieldDef f : request.getFields()) {
            if (!matchedFields.contains(f.getKey())) {
                response.getUnrecognized().add(f.getKey());
            }
        }
        log.info("语义配对完成：字段 {}，候选 {}，命中 {}，未识别 {}，token {}/{}，耗时 {}ms",
                request.getFields().size(), request.getCandidates().size(), response.getMatches().size(),
                response.getUnrecognized().size(), response.getPromptTokens(),
                response.getCompletionTokens(), response.getCostMs());
        return Result.success(response);
    }

    private List<Integer> allIndexes(MatchRequest request) {
        List<Integer> all = new ArrayList<>();
        for (int i = 0; i < request.getFields().size(); i++) {
            all.add(i);
        }
        return all;
    }

    /** 预算随字段数放大：2 个 → 400（下限），40 个 → 920 */
    static int maxTokensFor(int fieldCount) {
        return TokenBudget.clamp(TOKENS_PER_FIELD, fieldCount);
    }

    private void validate(MatchRequest request) {
        if (request == null || request.getFields().isEmpty()) {
            throw new BusinessException("字段列表为空");
        }
        if (request.getFields().size() > MAX_FIELDS) {
            throw new BusinessException("字段过多（上限 " + MAX_FIELDS + "），请分批");
        }
        if (request.getCandidates().size() > MAX_CANDIDATES) {
            throw new BusinessException("候选过多（上限 " + MAX_CANDIDATES + "），请先筛选");
        }
    }

    /**
     * 一次调用 + 解析，把结果追加到 {@code response}。
     * 模型/网络故障只降级（{@code ok=false}），绝不 500。
     */
    private Map<Integer, double[]> callOnce(MatchRequest request, List<Integer> fieldIndexes,
                                            int maxTokens, MatchResponse response) {
        Map<Integer, double[]> out = new LinkedHashMap<>();
        List<MatchRequest.FieldDef> subset = new ArrayList<>();
        for (Integer i : fieldIndexes) {
            subset.add(request.getFields().get(i));
        }
        String userPrompt = buildPrompt(subset, request.getCandidates());
        DeepSeekClient.ChatResult chat;
        try {
            chat = deepSeekClient.chat(SYSTEM_PROMPT, userPrompt, maxTokens);
        } catch (Exception e) {
            log.warn("语义配对调用失败（{} 个字段），按未识别处理: {}", subset.size(), e.getMessage());
            response.setOk(false);
            response.setMessage("模型调用失败");
            return out;
        }
        response.setPromptTokens(response.getPromptTokens() + chat.promptTokens());
        response.setCompletionTokens(response.getCompletionTokens() + chat.completionTokens());
        try {
            out = parseStrict(chat.content(), subset, request.getCandidates(), fieldIndexes, response);
            response.setOk(true);
        } catch (Exception e) {
            log.warn("语义配对输出无法解析（{} 个字段，max_tokens={}）: {}", subset.size(),
                    maxTokens, truncate(chat.content(), 200));
            response.setOk(false);
            if (response.getMessage() == null) {
                response.setMessage("模型输出不是合法 JSON");
            }
        }
        return out;
    }

    private String buildPrompt(List<MatchRequest.FieldDef> fields,
                               List<MatchRequest.Candidate> candidates) {
        StringBuilder sb = new StringBuilder("待填字段：\n");
        for (int i = 0; i < fields.size(); i++) {
            MatchRequest.FieldDef f = fields.get(i);
            sb.append(i).append(". ").append(f.getKey());
            if (f.getLabel() != null) {
                sb.append("（").append(f.getLabel()).append("）");
            }
            if (f.getSynonyms() != null && !f.getSynonyms().isEmpty()) {
                sb.append(" 别名: ").append(String.join("/", f.getSynonyms()));
            }
            if (f.getSample() != null && !f.getSample().isBlank()) {
                sb.append(" 示例: ").append(f.getSample());
            }
            sb.append('\n');
        }
        sb.append("\n候选片段：\n");
        for (int i = 0; i < candidates.size(); i++) {
            String text = candidates.get(i).getText() == null
                    ? "" : candidates.get(i).getText().replaceAll("\\s+", " ").trim();
            if (text.length() > MAX_CANDIDATE_CHARS) {
                text = text.substring(0, MAX_CANDIDATE_CHARS) + "…";
            }
            sb.append(i).append(". ").append(text).append('\n');
        }
        return sb.toString();
    }

    /**
     * 解析紧凑输出；越界序号、重复字段、低置信度都被丢弃。
     * {@code quote} 一律取服务端候选原文（防编造的结构性保证）。
     */
    private Map<Integer, double[]> parseStrict(String content, List<MatchRequest.FieldDef> subset,
                                               List<MatchRequest.Candidate> candidates,
                                               List<Integer> fieldIndexes, MatchResponse response) {
        Map<Integer, double[]> out = new LinkedHashMap<>();
        JsonNode root;
        try {
            root = MAPPER.readTree(content);
        } catch (Exception e) {
            throw new IllegalStateException("模型输出不是完整 JSON: " + e.getMessage(), e);
        }
        if (root == null || !root.isObject()) {
            throw new IllegalStateException("模型输出不是 JSON 对象");
        }
        JsonNode rows = root.path("m");
        if (!rows.isArray()) {
            log.info("语义配对输出里没有 m 数组：{}", truncate(content, 200));
            return out;
        }
        List<String> dropped = new ArrayList<>();
        Set<String> matchedFields = response.getMatches().stream()
                .map(MatchResponse.Match::getField).collect(Collectors.toCollection(LinkedHashSet::new));
        for (JsonNode row : rows) {
            if (!row.isArray() || row.size() < 2) {
                dropped.add(row.toString());
                continue;
            }
            int fieldIndex = row.get(0).asInt(-1);
            int candidateIndex = row.get(1).asInt(-1);
            if (fieldIndex < 0 || fieldIndex >= subset.size()
                    || candidateIndex < 0 || candidateIndex >= candidates.size()) {
                dropped.add("序号越界=" + fieldIndex + "/" + candidateIndex);
                continue;
            }
            MatchRequest.FieldDef field = subset.get(fieldIndex);
            if (matchedFields.contains(field.getKey())) {
                dropped.add(field.getKey() + "=重复");
                continue;
            }
            double confidence = row.size() >= 3 ? row.get(2).asDouble(0) : 0;
            if (confidence < MIN_CONFIDENCE) {
                dropped.add(field.getKey() + "=置信度" + confidence);
                continue;
            }
            MatchRequest.Candidate candidate = candidates.get(candidateIndex);
            MatchResponse.Match match = new MatchResponse.Match();
            match.setField(field.getKey());
            match.setCandidate(candidate.getId());
            // 原文一律以服务端候选为准
            match.setQuote(candidate.getText());
            match.setConfidence(confidence);
            response.getMatches().add(match);
            matchedFields.add(field.getKey());
            out.put(fieldIndexes.get(fieldIndex), new double[]{candidateIndex, confidence});
        }
        if (!dropped.isEmpty()) {
            log.info("语义配对清洗：丢弃 {} 条 {}", dropped.size(), dropped);
        }
        return out;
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
