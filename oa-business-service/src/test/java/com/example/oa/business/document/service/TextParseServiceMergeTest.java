package com.example.oa.business.document.service;

import com.example.oa.business.document.support.TextRuleParser;
import com.example.oa.business.document.vo.ParseTextResultVO;
import com.example.oa.common.dto.ExtractTextResponse;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * B34：规则结果与模型结果的合并口径。
 * <p>
 * 模型只做"复核 + 补漏"：能纠正规则值，但必须带可定位的 evidence；纯语义推断要给高置信度并单独标记。
 */
class TextParseServiceMergeTest {

    private static final String TEXT = "姓名：小明，年龄：17，联系方式 13800000000，小明，男，28岁";

    private static final List<TextParseService.LabeledField> FIELDS = List.of(
            new TextParseService.LabeledField("name", "姓名", List.of()),
            new TextParseService.LabeledField("age", "年龄", List.of()),
            new TextParseService.LabeledField("mobile", "手机号", List.of("联系方式")));

    private static ExtractTextResponse.Item ai(String key, String value, int confidence, String evidence) {
        ExtractTextResponse.Item item = new ExtractTextResponse.Item();
        item.setKey(key);
        item.setValue(value);
        item.setConfidence(confidence);
        item.setEvidence(evidence);
        return item;
    }

    private static TextRuleParser.Result rule(List<TextRuleParser.Hit> hits) {
        List<String> unmatched = new ArrayList<>();
        for (String key : List.of("name", "age", "mobile")) {
            if (hits.stream().noneMatch(h -> h.key().equals(key))) {
                unmatched.add(key);
            }
        }
        return new TextRuleParser.Result(hits, unmatched, List.of());
    }

    private static TextRuleParser.Hit hit(String key, String label, String value) {
        return new TextRuleParser.Hit(key, label, value, label + value, "A");
    }

    private static ParseTextResultVO.Item item(ParseTextResultVO vo, String key) {
        return vo.getItems().stream().filter(i -> i.getFieldKey().equals(key)).findFirst().orElse(null);
    }

    @Test
    void ruleAndAiResultsAreMergedInFieldOrder() {
        TextRuleParser.Result rule = rule(List.of(hit("name", "姓名", "小明"), hit("age", "年龄", "17")));
        ParseTextResultVO vo = TextParseService.merge(FIELDS, rule,
                List.of(ai("mobile", "13800000000", 90, "联系方式 13800000000")), TEXT);

        assertThat(vo.getItems()).hasSize(3);
        assertThat(item(vo, "name").getSource()).isEqualTo("RULE");
        assertThat(item(vo, "age").getSource()).isEqualTo("RULE");
        assertThat(item(vo, "mobile").getSource()).isEqualTo("AI");
        assertThat(item(vo, "mobile").getInferred()).isFalse();
        assertThat(vo.getUnmatched()).isEmpty();
        assertThat(vo.getInferred()).isEmpty();
    }

    @Test
    void lowConfidenceAiValueIsDropped() {
        ParseTextResultVO vo = TextParseService.merge(FIELDS, rule(List.of(hit("name", "姓名", "小明"))),
                List.of(ai("age", "17", 59, "年龄：17")), TEXT);
        assertThat(item(vo, "age")).isNull();
        assertThat(vo.getUnmatched()).contains("age");
    }

    @Test
    void aiValueNotInTextIsDropped() {
        ParseTextResultVO vo = TextParseService.merge(FIELDS, rule(List.of()),
                List.of(ai("age", "30", 95, "年龄：30")), TEXT);
        assertThat(vo.getItems()).isEmpty();
        assertThat(vo.getUnmatched()).contains("name", "age", "mobile");
    }

    @Test
    void correctionWithLocatableEvidenceWins() {
        TextRuleParser.Result rule = rule(List.of(hit("age", "年龄", "17")));
        ParseTextResultVO vo = TextParseService.merge(FIELDS, rule,
                List.of(ai("age", "28", 90, "小明，男，28岁")), TEXT);
        assertThat(item(vo, "age").getValue()).isEqualTo("28");
        assertThat(item(vo, "age").getSource()).isEqualTo("AI");
    }

    @Test
    void correctionWithoutEvidenceKeepsRuleValue() {
        TextRuleParser.Result rule = rule(List.of(hit("age", "年龄", "17")));
        ParseTextResultVO vo = TextParseService.merge(FIELDS, rule,
                List.of(ai("age", "28", 90, "")), TEXT);
        assertThat(item(vo, "age").getValue()).isEqualTo("17");
        assertThat(item(vo, "age").getSource()).isEqualTo("RULE");
    }

    @Test
    void clueBasedSupplementIsNotInferred() {
        ParseTextResultVO vo = TextParseService.merge(FIELDS, rule(List.of()),
                List.of(ai("mobile", "13800000000", 72, "联系方式 13800000000")), TEXT);
        assertThat(item(vo, "mobile").getSource()).isEqualTo("AI");
        assertThat(item(vo, "mobile").getInferred()).isFalse();
        assertThat(vo.getInferred()).isEmpty();
    }

    @Test
    void clueLessInferenceNeedsHighConfidence() {
        String text = "小明，男，28岁";
        ParseTextResultVO ok = TextParseService.merge(FIELDS,
                new TextRuleParser.Result(List.of(), List.of("name", "age", "mobile"), List.of()),
                List.of(ai("age", "28", 85, "28岁")), text);
        assertThat(item(ok, "age")).isNotNull();
        assertThat(item(ok, "age").getInferred()).isTrue();
        assertThat(ok.getInferred()).containsExactly("age");

        ParseTextResultVO low = TextParseService.merge(FIELDS,
                new TextRuleParser.Result(List.of(), List.of("name", "age", "mobile"), List.of()),
                List.of(ai("age", "28", 70, "28岁")), text);
        assertThat(item(low, "age")).isNull();
    }
}
