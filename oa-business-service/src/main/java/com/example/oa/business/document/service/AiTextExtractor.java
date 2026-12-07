package com.example.oa.business.document.service;

import com.example.oa.business.feign.DocumentAiClient;
import com.example.oa.common.dto.ExtractTextRequest;
import com.example.oa.common.dto.ExtractTextResponse;
import com.example.oa.common.result.Result;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 调 ai-service 做文本摘录（B34）。
 * <p>
 * 只做一件事：把字段列表与原文整篇送过去（不逐字段调用），拿回"从原文摘录到的值"。
 * 任何异常都降级成 {@code null}：规则层的结果必须照常返回，文本识别不能因为模型挂了就 500。
 * <p>
 * B36 的省钱三招：
 * <ol>
 *   <li><b>规则层已覆盖全部字段就不调用</b>——没有要补的漏，花这份钱没有收益；</li>
 *   <li>命中字段带 {@code currentValue} 送过去（"已定值"），模型只回纠正项，不再复述一遍；</li>
 *   <li>原文超过 {@value #MAX_SEGMENT_CHARS} 字符时<b>按行分段、逐段调用</b>，同键取高置信度，
 *       冲突留给业务层（保留规则值）。不静默截断。</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiTextExtractor {

    /** 单次送模型的最大字符数：一句 6000 字符约 3000 token 输入，再长就该分段 */
    static final int MAX_SEGMENT_CHARS = 6000;

    private final DocumentAiClient aiClient;

    /**
     * @param knownValues 规则层已命中的 key→value；命中的字段带"已定值"送出
     * @return AI 摘录的条目；模型不可用/超时/解析失败/无需调用时返回 {@code null}
     */
    public List<ExtractTextResponse.Item> extract(String text, List<ExtractTextRequest.Field> fields,
                                                  Map<String, String> knownValues) {
        if (text == null || text.isBlank() || fields == null || fields.isEmpty()) {
            return null;
        }
        Map<String, String> known = knownValues == null ? Map.of() : knownValues;
        List<ExtractTextRequest.Field> prepared = prepare(fields, known);
        boolean anyMissing = prepared.stream().anyMatch(f -> !hasValue(f.getCurrentValue()));
        if (!anyMissing) {
            // 规则层全中：模型没有要补的漏，直接省下这次调用
            log.info("规则层已覆盖全部 {} 个字段，跳过模型补漏", prepared.size());
            return null;
        }

        List<String> segments = split(text);
        if (segments.size() > 1) {
            log.info("原文 {} 字超过 {}，分 {} 段逐段摘录", text.length(), MAX_SEGMENT_CHARS, segments.size());
        }
        Map<String, ExtractTextResponse.Item> merged = new LinkedHashMap<>();
        boolean anyCallOk = false;
        boolean anyCallFailed = false;
        for (int i = 0; i < segments.size(); i++) {
            List<ExtractTextResponse.Item> items = callOnce(segments.get(i), prepared, i + 1, segments.size());
            if (items == null) {
                anyCallFailed = true;
                continue;
            }
            anyCallOk = true;
            for (ExtractTextResponse.Item item : items) {
                merge(merged, item);
            }
        }
        if (!anyCallOk) {
            return null;
        }
        if (anyCallFailed) {
            // 有分段失败：返回已拿到的部分，规则层照常兜底
            log.warn("部分分段摘录失败，只保留已拿到的 {} 条", merged.size());
        }
        return new ArrayList<>(merged.values());
    }

    private List<ExtractTextRequest.Field> prepare(List<ExtractTextRequest.Field> fields,
                                                   Map<String, String> known) {
        List<ExtractTextRequest.Field> out = new ArrayList<>(fields.size());
        for (ExtractTextRequest.Field field : fields) {
            ExtractTextRequest.Field copy = new ExtractTextRequest.Field();
            copy.setKey(field.getKey());
            copy.setLabel(field.getLabel());
            copy.setSynonyms(field.getSynonyms() == null ? new ArrayList<>() : new ArrayList<>(field.getSynonyms()));
            String value = field.getKey() == null ? null : known.get(field.getKey());
            copy.setCurrentValue(hasValue(value) ? value : null);
            out.add(copy);
        }
        return out;
    }

    /** 同键合并：分段之间给了同一个字段的候选值时，取置信度高的那条 */
    private static void merge(Map<String, ExtractTextResponse.Item> merged, ExtractTextResponse.Item item) {
        if (item == null || item.getKey() == null) {
            return;
        }
        ExtractTextResponse.Item existing = merged.get(item.getKey());
        if (existing == null) {
            merged.put(item.getKey(), item);
            return;
        }
        int left = existing.getConfidence() == null ? 0 : existing.getConfidence();
        int right = item.getConfidence() == null ? 0 : item.getConfidence();
        if (right > left) {
            merged.put(item.getKey(), item);
        }
    }

    /** 一次调用；失败返回 {@code null}（与"模型说没有"的空列表区分开） */
    private List<ExtractTextResponse.Item> callOnce(String text, List<ExtractTextRequest.Field> fields,
                                                    int seq, int total) {
        ExtractTextRequest request = new ExtractTextRequest();
        request.setText(text);
        request.setFields(new ArrayList<>(fields));
        try {
            Result<ExtractTextResponse> result = aiClient.extractText(request);
            if (result == null || result.getData() == null || result.getData().getItems() == null) {
                log.info("模型没有返回文本摘录结果，保持规则结果（第 {}/{} 段，{} 个字段）",
                        seq, total, fields.size());
                return null;
            }
            return result.getData().getItems();
        } catch (Exception e) {
            // 与 TemplateDetectService 的降级口径一致：模型不可用只 warn，业务照常
            log.warn("文本摘录调用失败（第 {}/{} 段），保持规则结果（{} 个字段）: {}",
                    seq, total, fields.size(), e.getMessage());
            return null;
        }
    }

    /**
     * 按行切段：每段不超过 {@value #MAX_SEGMENT_CHARS} 字符，优先断在换行处。
     * 单行本身超长时按字符硬切（<b>不丢内容</b>），并记一条日志。
     * 切出来的段按顺序拼回去必须与原文逐字相同。
     */
    static List<String> split(String text) {
        List<String> segments = new ArrayList<>();
        if (text.length() <= MAX_SEGMENT_CHARS) {
            segments.add(text);
            return segments;
        }
        int from = 0;
        while (from < text.length()) {
            int to = Math.min(from + MAX_SEGMENT_CHARS, text.length());
            if (to < text.length()) {
                int nl = text.lastIndexOf('\n', to - 1);
                if (nl >= from + 1) {
                    to = nl + 1;
                } else {
                    log.warn("原文有一行超过 {} 字符，按字符切开（内容不丢）", MAX_SEGMENT_CHARS);
                }
            }
            segments.add(text.substring(from, to));
            from = to;
        }
        return segments;
    }

    private static boolean hasValue(String value) {
        return value != null && !value.isBlank();
    }
}
