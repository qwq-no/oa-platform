package com.example.oa.business.document.service;

import com.example.oa.business.document.entity.DocFieldDict;
import com.example.oa.business.document.entity.DocLayoutField;
import com.example.oa.business.document.entity.DocTemplate;
import com.example.oa.business.document.support.TextRuleParser;
import com.example.oa.business.document.vo.ParseTextResultVO;
import com.example.oa.common.dto.ExtractTextRequest;
import com.example.oa.common.dto.ExtractTextResponse;
import com.example.oa.common.exception.BusinessException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 文本识别（B34）：规则层先跑，模型层只做"复核 + 补漏"。
 * <p>
 * 分工与红线：
 * <ul>
 *   <li>规则层：标签表 = 模板绑定字段的 label + 该模板字典里的 label/synonyms；宁可漏，不许错；</li>
 *   <li>模型层：只许从原文摘录；补漏是它的主职责，但它给的值必须能在原文定位，否则丢弃；</li>
 *   <li>纠正：只有"带 evidence + 新值可定位"才允许覆盖规则值；否则保留规则值；</li>
 *   <li>推断：evidence 里没有该字段任何标签线索的，必须 confidence ≥ 80 且标 {@code inferred=true}；</li>
 *   <li>降级：模型不可用时整页返回规则结果，HTTP 200。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TextParseService {

    /** 模型值的最低置信度：低于它一律不采信 */
    static final int MIN_AI_CONFIDENCE = 60;

    /** 纯语义推断（evidence 里没有标签线索）的门槛 */
    static final int MIN_INFERRED_CONFIDENCE = 80;

    private final TemplateService templateService;
    private final LayoutService layoutService;
    private final DocFieldDictService dictService;
    private final AiTextExtractor aiTextExtractor;
    private final ObjectMapper objectMapper;

    /** 参与识别的字段：模板绑定的键 + 标签 + 别名 */
    public record LabeledField(String key, String label, List<String> synonyms) {
    }

    public ParseTextResultVO parse(Long templateId, String text) {
        if (templateId == null) {
            throw new BusinessException("templateId 不能为空");
        }
        DocTemplate template = templateService.require(templateId);
        if (text == null || text.isBlank()) {
            throw new BusinessException("原文为空");
        }
        List<LabeledField> fields = labeledFields(template.getId());
        if (fields.isEmpty()) {
            throw new BusinessException("模板还没有字段绑定，请先在设置里标注");
        }

        TextRuleParser.Result rule = TextRuleParser.parse(text, toSpecs(fields));
        if (!rule.notes().isEmpty()) {
            log.info("文本规则层：命中 {}，未命中 {}，备注 {}", rule.hits().size(),
                    rule.unmatchedKeys().size(), rule.notes());
        }
        Map<String, String> ruleValues = new LinkedHashMap<>();
        for (TextRuleParser.Hit hit : rule.hits()) {
            ruleValues.putIfAbsent(hit.key(), hit.value());
        }
        List<ExtractTextResponse.Item> aiItems = aiTextExtractor.extract(text, toAiFields(fields), ruleValues);
        ParseTextResultVO vo = merge(fields, rule, aiItems, text);
        log.info("文本识别：字段 {}，填充 {}（AI {}），推断 {}，未命中 {}",
                fields.size(), vo.getItems().size(), vo.getItems().stream()
                        .filter(i -> "AI".equals(i.getSource())).count(),
                vo.getInferred().size(), vo.getUnmatched().size());
        return vo;
    }

    // ---------------- 字段与别名 ----------------

    List<LabeledField> labeledFields(Long templateId) {
        List<DocLayoutField> layoutFields = layoutService.list(templateId);
        Map<String, List<String>> aliases = new LinkedHashMap<>();
        Map<String, String> dictLabels = new LinkedHashMap<>();
        for (DocFieldDict row : dictService.list(templateId, null)) {
            if (row.getFieldKey() == null || row.getFieldKey().isBlank()) {
                continue;
            }
            String key = row.getFieldKey().trim();
            if (row.getLabel() != null && !row.getLabel().isBlank()) {
                dictLabels.putIfAbsent(key, row.getLabel().trim());
            }
            List<String> list = aliases.computeIfAbsent(key, k -> new ArrayList<>());
            for (String synonym : parseSynonyms(row.getSynonyms())) {
                if (!list.contains(synonym)) {
                    list.add(synonym);
                }
            }
        }

        Map<String, LabeledField> byKey = new LinkedHashMap<>();
        for (DocLayoutField field : layoutFields) {
            if (field.getFieldKey() == null || field.getFieldKey().isBlank()) {
                continue;
            }
            String key = field.getFieldKey().trim();
            if (byKey.containsKey(key)) {
                continue;
            }
            String label = field.getLabel() != null && !field.getLabel().isBlank()
                    ? field.getLabel().trim() : dictLabels.get(key);
            if (label == null || label.isBlank()) {
                continue;
            }
            Set<String> synonyms = new LinkedHashSet<>(aliases.getOrDefault(key, List.of()));
            // 字典里的中文名与绑定标签不同时，也当成一个别名（两套口径都认）
            String dictLabel = dictLabels.get(key);
            if (dictLabel != null && !dictLabel.isBlank() && !dictLabel.equals(label)) {
                synonyms.add(dictLabel);
            }
            synonyms.remove(label);
            byKey.put(key, new LabeledField(key, label, List.copyOf(synonyms)));
        }
        return List.copyOf(byKey.values());
    }

    private List<TextRuleParser.FieldSpec> toSpecs(List<LabeledField> fields) {
        List<TextRuleParser.FieldSpec> specs = new ArrayList<>();
        for (LabeledField f : fields) {
            specs.add(new TextRuleParser.FieldSpec(f.key(), f.label(), f.synonyms()));
        }
        return specs;
    }

    private List<ExtractTextRequest.Field> toAiFields(List<LabeledField> fields) {
        List<ExtractTextRequest.Field> out = new ArrayList<>();
        for (LabeledField f : fields) {
            ExtractTextRequest.Field field = new ExtractTextRequest.Field();
            field.setKey(f.key());
            field.setLabel(f.label());
            field.setSynonyms(new ArrayList<>(f.synonyms()));
            out.add(field);
        }
        return out;
    }

    private List<String> parseSynonyms(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<String> list = objectMapper.readValue(json, new TypeReference<List<String>>() {
            });
            return list == null ? List.of() : list.stream().filter(s -> s != null && !s.isBlank())
                    .map(String::trim).toList();
        } catch (Exception e) {
            return List.of();
        }
    }

    // ---------------- 合并规则结果与模型结果 ----------------

    static ParseTextResultVO merge(List<LabeledField> fields, TextRuleParser.Result rule,
                                   List<ExtractTextResponse.Item> aiItems, String text) {
        Map<String, LabeledField> specByKey = new LinkedHashMap<>();
        for (LabeledField f : fields) {
            specByKey.put(f.key(), f);
        }
        Map<String, ParseTextResultVO.Item> byKey = new LinkedHashMap<>();
        for (TextRuleParser.Hit hit : rule.hits()) {
            LabeledField field = specByKey.get(hit.key());
            if (field == null) {
                continue;
            }
            ParseTextResultVO.Item item = new ParseTextResultVO.Item();
            item.setFieldKey(field.key());
            item.setLabel(field.label());
            item.setValue(hit.value());
            item.setSource("RULE");
            item.setConfidence(100);
            item.setEvidence(hit.evidence());
            item.setInferred(false);
            byKey.put(field.key(), item);
        }

        if (aiItems != null) {
            for (ExtractTextResponse.Item ai : aiItems) {
                if (ai == null || ai.getKey() == null) {
                    continue;
                }
                LabeledField field = specByKey.get(ai.getKey().trim());
                if (field == null) {
                    continue;
                }
                String value = ai.getValue() == null ? "" : ai.getValue().trim();
                String evidence = ai.getEvidence() == null ? "" : ai.getEvidence().trim();
                int confidence = ai.getConfidence() == null ? 0 : ai.getConfidence();
                if (value.isEmpty() || value.length() > TextRuleParser.MAX_VALUE_LEN) {
                    continue;
                }
                if (confidence < MIN_AI_CONFIDENCE) {
                    continue;
                }
                if (!locatable(value, text)) {
                    log.info("AI 值不在原文里（疑似编造），丢弃：{}={}", field.key(), value);
                    continue;
                }
                // 语义类线索（联系方式→手机号）模型判断得了；它没给就退回词面启发式
                boolean inferred = ai.getInferred() != null
                        ? ai.getInferred()
                        : !hasLabelClue(evidence, field);
                if (inferred && confidence < MIN_INFERRED_CONFIDENCE) {
                    log.info("AI 语义推断置信度不足（{} < {}），丢弃：{}={}", confidence,
                            MIN_INFERRED_CONFIDENCE, field.key(), value);
                    continue;
                }

                ParseTextResultVO.Item existing = byKey.get(field.key());
                if (existing != null) {
                    if (existing.getValue().equals(value)) {
                        continue;
                    }
                    // 纠正规则值：必须带 evidence 且 evidence 能在原文定位，否则保留规则值
                    if (evidence.isEmpty() || !locatable(evidence, text)) {
                        log.info("AI 想纠正 {} 但没有可定位的 evidence，保留规则值", field.key());
                        continue;
                    }
                    existing.setValue(value);
                    existing.setSource("AI");
                    existing.setConfidence(confidence);
                    existing.setEvidence(evidence);
                    existing.setInferred(inferred);
                    continue;
                }
                ParseTextResultVO.Item item = new ParseTextResultVO.Item();
                item.setFieldKey(field.key());
                item.setLabel(field.label());
                item.setValue(value);
                item.setSource("AI");
                item.setConfidence(confidence);
                item.setEvidence(evidence);
                item.setInferred(inferred);
                byKey.put(field.key(), item);
            }
        }

        ParseTextResultVO vo = new ParseTextResultVO();
        for (LabeledField field : fields) {
            ParseTextResultVO.Item item = byKey.get(field.key());
            if (item == null) {
                vo.getUnmatched().add(field.key());
                continue;
            }
            vo.getItems().add(item);
            if (Boolean.TRUE.equals(item.getInferred())) {
                vo.getInferred().add(field.key());
            }
        }
        return vo;
    }

    /** evidence 里有没有该字段的标签/别名线索（"年龄17岁"、"联系方式 138…"这类算有） */
    static boolean hasLabelClue(String evidence, LabeledField field) {
        String flat = TextRuleParser.flatten(evidence);
        if (flat.isEmpty()) {
            return false;
        }
        if (field.label() != null && flat.contains(TextRuleParser.flatten(field.label()))) {
            return true;
        }
        for (String synonym : field.synonyms()) {
            if (synonym != null && !synonym.isBlank() && flat.contains(TextRuleParser.flatten(synonym))) {
                return true;
            }
        }
        return false;
    }

    /** 值是不是原文里逐字出现的片段（忽略空白差异） */
    static boolean locatable(String value, String text) {
        String flatValue = TextRuleParser.flatten(value);
        return !flatValue.isEmpty() && TextRuleParser.flatten(text).contains(flatValue);
    }
}
