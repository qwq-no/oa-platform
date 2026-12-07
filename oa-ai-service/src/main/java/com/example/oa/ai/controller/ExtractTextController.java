package com.example.oa.ai.controller;

import com.example.oa.ai.client.DeepSeekClient;
import com.example.oa.ai.support.TokenBudget;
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
 * <p>
 * 协议（B36 降本）：{@code {"i":[[字段序号,"值",置信度]],"inf":[字段序号]}}。
 * 模型不再抄 evidence 原文，也<b>不再要求它数下标</b>——下标由服务端在原文里定位，
 * {@code evidence} 由服务端把命中位置扩到整行还原，并校验"值确实能定位"。
 * <p>
 * 为什么没按任务书用 {@code [字段序号,"值",置信度,start,end]}：实测推理型模型为了算下标
 * 会把预算全花在 reasoning 上（{@code finish_reason=length}、content 为空，1020/2040 两次都没救回来）。
 * 定位交给服务端既省掉这段推理，又仍然把"编造原文"挡在结构上；模型若碰巧给了下标也照样接受。
 */
@Slf4j
@RestController
@RequestMapping("/extract")
@RequiredArgsConstructor
public class ExtractTextController {

    private static final int MAX_FIELDS = 50;
    private static final int MAX_TEXT = 8000;
    private static final int MAX_EVIDENCE = 200;

    /** 输出预算：每字段约 45 token（含值本身），下限 400、上限 3000 */
    private static final int TOKENS_PER_FIELD = 45;

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final String SYSTEM_PROMPT = """
            你是单证信息摘录助手。用户给你一段原文和一组字段（按序号给出：key、中文标签 label、别名 synonyms）。
            任务：从原文里找出每个字段对应的值。
            规则：
            1. 只能摘录原文中逐字出现的片段，不许改写、缩写、补全、翻译或推断；
            2. 找不到就不要输出这个字段，绝对不许编造；
            3. 值只取"值本身"，不要把标签、冒号、单位备注一起带进来，越短越好；
            4. confidence 0-100：原文有明确标签且值紧跟其后给 90 以上；只有语义线索（如"28岁"推年龄）给 60-85；
            5. 标了"已定值"的字段表示规则层已经取到该值：只有原文里存在更准确的值时才输出它来纠正，否则不要输出；
            6. 完全没有标签线索、只能从上下文推断的字段，把它的序号放进 inf 数组（这些字段 confidence 不得超过 85）；
            7. 一个都找不到时必须输出 {"i":[],"inf":[]}，不要输出空字符串；
               只输出 JSON，不要输出下标、不要复述原文片段、不要解释——位置由服务端自己定位。
            输出格式：
            {"i":[[0,"李明",95],[1,"男",95]],"inf":[3]}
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
        ExtractTextResponse response = new ExtractTextResponse();
        try {
            response.getItems().addAll(askMissing(source, fields));
        } catch (Exception e) {
            // 模型不可用/输出坏掉都不许影响规则层：整页降级为空
            log.warn("文本摘录失败，返回空结果（{} 个字段）: {}", fields.size(), e.getMessage());
        }
        return Result.success(response);
    }

    /**
     * 预算随字段数放大：1 个 → 400（下限），20 个 → 1020，50 个 → 2370。
     * <p>
     * B36 把上限从 6000 收到 3000：紧凑协议下 50 项输出约 1000 token，
     * 剩下的余量留给推理型模型的 reasoning（它会把预算先花在思考上）。
     */
    static int maxTokensFor(int fieldCount) {
        return TokenBudget.clamp(TOKENS_PER_FIELD, fieldCount);
    }

    /** 第一次送全量；缺的字段（既没值也没"已定值"）只补一次，合计最多 2 次调用 */
    private List<ExtractTextResponse.Item> askMissing(String text, List<ExtractTextRequest.Field> fields) {
        int budget = maxTokensFor(fields.size());
        AskResult first = callOnce(text, fields, budget);
        Map<String, ExtractTextResponse.Item> got = new LinkedHashMap<>(first.items());

        List<ExtractTextRequest.Field> missing = new ArrayList<>();
        for (ExtractTextRequest.Field f : fields) {
            if (!got.containsKey(f.getKey()) && !hasKnownValue(f)) {
                missing.add(f);
            }
        }
        // 输出坏了、或只回了一部分才补；模型明确说"都没找到"（空数组）不再花钱
        boolean worthRetry = !first.parsedOk() || !first.items().isEmpty();
        if (!missing.isEmpty() && worthRetry) {
            int retryBudget = TokenBudget.doubled(budget);
            log.warn("文本摘录缺失 {} 个字段，只对缺失项重试一次，max_tokens={}", missing.size(), retryBudget);
            for (Map.Entry<String, ExtractTextResponse.Item> e : callOnce(text, missing, retryBudget).items().entrySet()) {
                got.putIfAbsent(e.getKey(), e.getValue());
            }
        }

        List<ExtractTextResponse.Item> out = new ArrayList<>();
        for (ExtractTextRequest.Field f : fields) {
            ExtractTextResponse.Item item = got.get(f.getKey());
            if (item != null) {
                out.add(item);
            }
        }
        return out;
    }

    /** @param parsedOk 输出是否是完整可解析的 JSON（决定要不要补一次） */
    private record AskResult(Map<String, ExtractTextResponse.Item> items, boolean parsedOk) {
    }

    private AskResult callOnce(String text, List<ExtractTextRequest.Field> fields, int maxTokens) {
        String prompt = buildPrompt(text, fields);
        DeepSeekClient.ChatResult chat;
        try {
            chat = deepSeekClient.chat(SYSTEM_PROMPT, prompt, maxTokens);
        } catch (Exception e) {
            log.warn("文本摘录调用失败（{} 个字段），本批跳过: {}", fields.size(), e.getMessage());
            return new AskResult(new LinkedHashMap<>(), false);
        }
        try {
            Map<String, ExtractTextResponse.Item> out = parseStrict(chat.content(), text, fields);
            log.info("文本摘录：字段 {}，采纳 {}，max_tokens={}，token {}/{}",
                    fields.size(), out.size(), maxTokens, chat.promptTokens(), chat.completionTokens());
            return new AskResult(out, true);
        } catch (Exception e) {
            log.warn("文本摘录输出无法解析（{} 个字段，max_tokens={}）: {}",
                    fields.size(), maxTokens, e.getMessage());
            return new AskResult(new LinkedHashMap<>(), false);
        }
    }

    private static boolean hasKnownValue(ExtractTextRequest.Field field) {
        return field.getCurrentValue() != null && !field.getCurrentValue().isBlank();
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
        for (int i = 0; i < fields.size(); i++) {
            ExtractTextRequest.Field f = fields.get(i);
            sb.append(i).append(". key=").append(f.getKey()).append(" label=").append(f.getLabel());
            if (f.getSynonyms() != null && !f.getSynonyms().isEmpty()) {
                sb.append(" synonyms=").append(String.join("/", f.getSynonyms()));
            }
            if (hasKnownValue(f)) {
                sb.append(" 已定值=").append(f.getCurrentValue());
            }
            sb.append('\n');
        }
        sb.append("\n原文：\n<<<\n").append(text).append("\n>>>\n");
        return sb.toString();
    }

    /**
     * 严格解析：序号必须落在请求内、同一字段只留一条、值必须能在原文定位。
     * 优先用模型给的 {@code [start,end)} 还原片段；下标不合法或对不上时退回服务端定位。
     * JSON 本身坏掉时直接抛，由上层决定是否只补缺失项。
     */
    private Map<String, ExtractTextResponse.Item> parseStrict(String content, String text,
                                                              List<ExtractTextRequest.Field> fields) {
        JsonNode root;
        try {
            root = MAPPER.readTree(content);
        } catch (Exception e) {
            throw new IllegalStateException("模型输出不是完整 JSON: " + e.getMessage(), e);
        }
        if (root == null || !root.isObject()) {
            throw new IllegalStateException("模型输出不是 JSON 对象");
        }
        Set<Integer> inferredIndexes = new LinkedHashSet<>();
        for (JsonNode node : root.path("inf")) {
            inferredIndexes.add(node.asInt(-1));
        }
        JsonNode rows = root.path("i");
        if (!rows.isArray()) {
            log.info("文本摘录输出里没有 i 数组：{}", truncate(content, 200));
            return new LinkedHashMap<>();
        }

        Map<String, ExtractTextResponse.Item> out = new LinkedHashMap<>();
        List<String> dropped = new ArrayList<>();
        for (JsonNode row : rows) {
            if (!row.isArray() || row.size() < 3) {
                dropped.add(row.toString());
                continue;
            }
            int index = row.get(0).asInt(-1);
            if (index < 0 || index >= fields.size()) {
                dropped.add("序号越界=" + index);
                continue;
            }
            ExtractTextRequest.Field field = fields.get(index);
            if (out.containsKey(field.getKey())) {
                dropped.add(field.getKey() + "=重复");
                continue;
            }
            String value = row.get(1).asText("").trim();
            if (value.isEmpty()) {
                dropped.add(field.getKey() + "=空值");
                continue;
            }
            int start = row.size() > 3 ? row.get(3).asInt(-1) : -1;
            int end = row.size() > 4 ? row.get(4).asInt(-1) : -1;
            String evidence = locate(text, value, start, end);
            if (evidence == null) {
                dropped.add(field.getKey() + "=值不在原文:" + value);
                continue;
            }
            ExtractTextResponse.Item item = new ExtractTextResponse.Item();
            item.setKey(field.getKey());
            item.setValue(value);
            item.setConfidence(row.get(2).asInt(0));
            item.setEvidence(evidence);
            item.setInferred(inferredIndexes.contains(index));
            out.put(field.getKey(), item);
        }
        if (!dropped.isEmpty()) {
            log.info("文本摘录清洗：丢弃 {} 条 {}", dropped.size(), dropped);
        }
        return out;
    }

    /**
     * 定位并还原证据片段：
     * <ol>
     *   <li>模型若给了合法下标且片段里确实含该值 → 认为命中；</li>
     *   <li>否则在原文里直接找该值（先原样、再忽略空白差异）；</li>
     *   <li>命中后把 evidence 扩到<b>整行</b>（最长 {@value #MAX_EVIDENCE} 字），找不到返回 null。</li>
     * </ol>
     */
    static String locate(String text, String value, int start, int end) {
        String flatValue = flatten(value);
        if (flatValue.isEmpty()) {
            return null;
        }
        if (start >= 0 && end > start && end <= text.length()
                && flatten(text.substring(start, end)).contains(flatValue)) {
            return lineContext(text, start, end);
        }
        int at = text.indexOf(value);
        if (at >= 0) {
            return lineContext(text, at, at + value.length());
        }
        // 原文换行/缩进与模型给的片段常有细微差别：按"压缩机"定位，再映射回原串
        StringBuilder flat = new StringBuilder(text.length());
        int[] map = new int[text.length()];
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (!Character.isWhitespace(c) && c != '　') {
                map[flat.length()] = i;
                flat.append(c);
            }
        }
        int pos = flat.indexOf(flatValue);
        if (pos < 0) {
            return null;
        }
        int from = map[pos];
        int to = map[pos + flatValue.length() - 1] + 1;
        return lineContext(text, from, to);
    }

    /** 把命中区间扩到所在的整行；整行过长时只取命中点前后各 {@value #MAX_EVIDENCE} 字的窗口 */
    private static String lineContext(String text, int from, int to) {
        int lineStart = Math.max(0, text.lastIndexOf('\n', Math.max(0, from - 1)) + 1);
        int lineEnd = text.indexOf('\n', Math.min(to, text.length()));
        if (lineEnd < 0) {
            lineEnd = text.length();
        }
        String line = text.substring(lineStart, lineEnd).trim();
        if (line.length() <= MAX_EVIDENCE) {
            return line;
        }
        int windowFrom = Math.max(lineStart, from - MAX_EVIDENCE / 2);
        int windowTo = Math.min(lineEnd, windowFrom + MAX_EVIDENCE);
        return text.substring(windowFrom, windowTo).trim();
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
