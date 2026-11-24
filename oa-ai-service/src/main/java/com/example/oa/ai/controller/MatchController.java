package com.example.oa.ai.controller;

import com.example.oa.ai.client.DeepSeekClient;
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

import java.util.LinkedHashMap;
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
 * 防编造：模型只能返回候选编号，{@code quote} 由服务端从候选原文回填。
 */
@Slf4j
@RestController
@RequestMapping("/extract")
@RequiredArgsConstructor
public class MatchController {

    private static final int MAX_FIELDS = 40;
    private static final int MAX_CANDIDATES = 60;
    private static final int MAX_CANDIDATE_CHARS = 200;

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final String SYSTEM_PROMPT = """
            你是单证字段抽取助手。用户会给出待填字段和候选片段。
            任务：判断每个字段对应哪一个候选片段。
            规则：
            1. 只能从给出的候选片段中选择，禁止编造候选之外的内容；
            2. 候选是"标签：值"形式时，取"值"部分对应的候选；
            3. 没有把握的字段必须放进 unrecognized，不要猜测；
            4. 只输出 JSON，不要输出解释文字。
            输出格式：
            {"matches":[{"field":"字段键","candidate":候选编号,"confidence":0.0到1.0}],"unrecognized":["字段键"]}
            """;

    private final DeepSeekClient deepSeekClient;

    @PostMapping("/match")
    public Result<MatchResponse> match(@RequestBody MatchRequest request) {
        validate(request);
        long start = System.currentTimeMillis();

        String userPrompt = buildPrompt(request);
        DeepSeekClient.ChatResult chat = deepSeekClient.chat(SYSTEM_PROMPT, userPrompt);

        MatchResponse response = parse(chat.content(), request);
        response.setPromptTokens(chat.promptTokens());
        response.setCompletionTokens(chat.completionTokens());
        response.setCostMs(System.currentTimeMillis() - start);
        log.info("语义配对完成：字段 {}，候选 {}，命中 {}，token {}/{}，耗时 {}ms",
                request.getFields().size(), request.getCandidates().size(), response.getMatches().size(),
                chat.promptTokens(), chat.completionTokens(), response.getCostMs());
        return Result.success(response);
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

    private String buildPrompt(MatchRequest request) {
        StringBuilder sb = new StringBuilder();
        sb.append("待填字段：\n");
        for (MatchRequest.FieldDef f : request.getFields()) {
            sb.append("- ").append(f.getKey());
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
        for (MatchRequest.Candidate c : request.getCandidates()) {
            String text = c.getText() == null ? "" : c.getText().replaceAll("\\s+", " ").trim();
            if (text.length() > MAX_CANDIDATE_CHARS) {
                text = text.substring(0, MAX_CANDIDATE_CHARS) + "…";
            }
            sb.append('[').append(c.getId()).append("] ").append(text).append('\n');
        }
        return sb.toString();
    }

    /** 解析模型输出；任何不合法的字段或候选编号都被丢弃，不采信模型给出的原文 */
    MatchResponse parse(String content, MatchRequest request) {
        MatchResponse response = new MatchResponse();
        Map<String, MatchRequest.FieldDef> fieldMap = request.getFields().stream()
                .collect(Collectors.toMap(MatchRequest.FieldDef::getKey, f -> f, (a, b) -> a));
        Map<Integer, String> candidateText = new LinkedHashMap<>();
        request.getCandidates().forEach(c -> candidateText.put(c.getId(), c.getText()));

        try {
            JsonNode root = MAPPER.readTree(content);
            // readTree 对纯文本也返回节点，必须显式确认是对象，否则"这不是 JSON"会被当成空结果
            if (root == null || !root.isObject()) {
                throw new IllegalStateException("模型输出不是 JSON 对象");
            }
            Set<String> matched = new java.util.LinkedHashSet<>();
            for (JsonNode node : root.path("matches")) {
                String field = node.path("field").asText("");
                int candidateId = node.path("candidate").asInt(-1);
                if (!fieldMap.containsKey(field) || !candidateText.containsKey(candidateId)) {
                    log.debug("丢弃非法配对: field={} candidate={}", field, candidateId);
                    continue;
                }
                MatchResponse.Match match = new MatchResponse.Match();
                match.setField(field);
                match.setCandidate(candidateId);
                // 原文一律以服务端候选为准
                match.setQuote(candidateText.get(candidateId));
                match.setConfidence(node.path("confidence").asDouble(0.8));
                response.getMatches().add(match);
                matched.add(field);
            }
            for (JsonNode node : root.path("unrecognized")) {
                String field = node.asText("");
                if (fieldMap.containsKey(field)) {
                    response.getUnrecognized().add(field);
                }
            }
            // 模型既没匹配也没声明未识别的字段，统一按未识别处理
            fieldMap.keySet().stream()
                    .filter(k -> !matched.contains(k) && !response.getUnrecognized().contains(k))
                    .forEach(response.getUnrecognized()::add);
            // 解析成功才置 ok，避免上层把"输出不合法"当成成功
            response.setOk(true);
        } catch (Exception e) {
            log.warn("模型输出无法解析: {}", content);
            response.setOk(false);
            response.setMessage("模型输出不是合法 JSON");
            response.getUnrecognized().addAll(fieldMap.keySet());
        }
        return response;
    }

    /** 供健康检查确认 Key 是否就绪 */
    public boolean keyConfigured() {
        return deepSeekClient.configured();
    }

    private static List<String> emptyIfNull(List<String> list) {
        return list == null ? List.of() : list;
    }
}
