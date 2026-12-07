package com.example.oa.business.document.support;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * B34：文本规则层（模式 A/B/C）。
 * <p>
 * 全部用例都在钉一件事：<b>宁可漏，不许错</b>——取不准的片段进 unmatched，绝不猜着填。
 */
class TextRuleParserTest {

    private static final List<TextRuleParser.FieldSpec> SPECS = List.of(
            new TextRuleParser.FieldSpec("name", "姓名", List.of()),
            new TextRuleParser.FieldSpec("namePinyin", "姓名拼音", List.of()),
            new TextRuleParser.FieldSpec("age", "年龄", List.of()),
            new TextRuleParser.FieldSpec("address", "住址", List.of()),
            new TextRuleParser.FieldSpec("phone", "电话", List.of("手机号")),
            new TextRuleParser.FieldSpec("remark", "备注", List.of()),
            new TextRuleParser.FieldSpec("company", "船公司", List.of()),
            new TextRuleParser.FieldSpec("dest", "目的港", List.of("卸货港")));

    private static TextRuleParser.Result parse(String text) {
        return TextRuleParser.parse(text, SPECS);
    }

    private static String value(TextRuleParser.Result result, String key) {
        return result.hits().stream().filter(h -> h.key().equals(key))
                .map(TextRuleParser.Hit::value).findFirst().orElse(null);
    }

    // ---------- 模式 A 正向 ----------

    @Test
    void colonKeyValue() {
        TextRuleParser.Result r = parse("姓名：小明");
        assertThat(value(r, "name")).isEqualTo("小明");
        assertThat(r.hits().get(0).pattern()).isEqualTo("A");
        assertThat(r.unmatchedKeys()).doesNotContain("name");
    }

    @Test
    void shiSeparator() {
        assertThat(value(parse("姓名是小明"), "name")).isEqualTo("小明");
    }

    @Test
    void twoSpacesSeparator() {
        assertThat(value(parse("姓名  小明"), "name")).isEqualTo("小明");
    }

    /** B36：单个空格也算分隔符（以前只有 ≥2 个空格才认，"姓名 小明"会整段落到模型） */
    @Test
    void singleSpaceSeparator() {
        TextRuleParser.Result r = parse("姓名 小明");
        assertThat(value(r, "name")).isEqualTo("小明");
        assertThat(r.hits().get(0).pattern()).isEqualTo("A");
        assertThat(value(parse("姓名 张 三"), "name")).isEqualTo("张 三");
    }

    /** B36：Tab 分隔同样走规则层 */
    @Test
    void tabSeparator() {
        TextRuleParser.Result r = parse("姓名\t小明");
        assertThat(value(r, "name")).isEqualTo("小明");
        assertThat(r.hits().get(0).pattern()).isEqualTo("A");
    }

    /** B36：单空格分隔但值里还夹着另一个标签时，宁可不取（不把下一对一起吞掉） */
    @Test
    void singleSpaceWithAnotherLabelIsNotGuessed() {
        TextRuleParser.Result r = parse("姓名 张三 年龄 17");
        assertThat(value(r, "name")).isNull();
        assertThat(r.unmatchedKeys()).contains("name");
    }

    @Test
    void valueKeepsInnerColon() {
        TextRuleParser.Result r = parse("备注：10:30 到访");
        assertThat(value(r, "remark")).isEqualTo("10:30 到访");
    }

    @Test
    void longerLabelWins() {
        TextRuleParser.Result r = parse("姓名：小明\n姓名拼音：XIAOMING");
        assertThat(value(r, "name")).isEqualTo("小明");
        assertThat(value(r, "namePinyin")).isEqualTo("XIAOMING");
    }

    @Test
    void labelWithSpacesInside() {
        assertThat(value(parse("船 公 司：COSCO"), "company")).isEqualTo("COSCO");
    }

    @Test
    void multilineValueStopsAtNextLabel() {
        TextRuleParser.Result r = parse("住址：江苏省苏州市\n工业园区\n电话是0512-12345678");
        assertThat(value(r, "address")).isEqualTo("江苏省苏州市\n工业园区");
        assertThat(value(r, "phone")).isEqualTo("0512-12345678");
    }

    @Test
    void synonymAlsoMatches() {
        assertThat(value(parse("手机号：13800000000"), "phone")).isEqualTo("13800000000");
    }

    // ---------- 模式 A 反向（必须 unmatched） ----------

    @Test
    void labelWithoutSeparatorIsRejected() {
        TextRuleParser.Result r = parse("年龄17岁");
        assertThat(r.hits()).isEmpty();
        assertThat(r.unmatchedKeys()).contains("age");
        assertThat(r.notes()).anyMatch(n -> n.contains("没有分隔符"));
    }

    @Test
    void emptyValueIsRejected() {
        TextRuleParser.Result r = parse("姓名：");
        assertThat(r.hits()).isEmpty();
        assertThat(r.unmatchedKeys()).contains("name");
    }

    @Test
    void valueEqualToLabelIsRejected() {
        TextRuleParser.Result r = parse("姓名：年龄");
        assertThat(r.hits()).isEmpty();
        assertThat(r.unmatchedKeys()).contains("name");
    }

    @Test
    void tooLongValueIsRejected() {
        String longValue = "长".repeat(41);
        TextRuleParser.Result r = parse("姓名：" + longValue);
        assertThat(r.hits()).isEmpty();
        assertThat(r.unmatchedKeys()).contains("name");
    }

    @Test
    void repeatedLabelOnlyTakesFirst() {
        TextRuleParser.Result r = parse("姓名：小明\n姓名：小红");
        assertThat(value(r, "name")).isEqualTo("小明");
        assertThat(r.notes()).anyMatch(n -> n.contains("重复出现"));
    }

    @Test
    void commaContinuesPreviousValue() {
        TextRuleParser.Result r = parse("住址：苏州，江苏");
        assertThat(value(r, "address")).isEqualTo("苏州，江苏");
    }

    @Test
    void ambiguousSegmentIsNotGluedToPrevious() {
        TextRuleParser.Result r = parse("姓名：小明，年龄17岁");
        assertThat(value(r, "name")).isEqualTo("小明");
        assertThat(r.unmatchedKeys()).contains("age");
    }

    @Test
    void valueContainingLabelWithSeparatorIsRejected() {
        TextRuleParser.Result r = parse("姓名：住址：苏州");
        assertThat(r.hits()).isEmpty();
        assertThat(r.unmatchedKeys()).contains("name");
    }

    // ---------- 模式 B 并列式 ----------

    @Test
    void parallelBothHit() {
        TextRuleParser.Result r = parse("姓名、年龄分别是 小明、17");
        assertThat(value(r, "name")).isEqualTo("小明");
        assertThat(value(r, "age")).isEqualTo("17");
    }

    @Test
    void parallelCountMismatchDropsWholeGroup() {
        TextRuleParser.Result r = parse("姓名、年龄分别是 小明");
        assertThat(r.hits()).isEmpty();
        assertThat(r.unmatchedKeys()).contains("name", "age");
        assertThat(r.notes()).anyMatch(n -> n.contains("数量不等"));
    }

    // ---------- 模式 C 换行式 ----------

    @Test
    void nextLineValue() {
        TextRuleParser.Result r = parse("姓名\n小明");
        assertThat(value(r, "name")).isEqualTo("小明");
        assertThat(r.hits().get(0).pattern()).isEqualTo("C");
    }

    @Test
    void nextLineIsAnotherLabelThenNoValue() {
        TextRuleParser.Result r = parse("姓名\n年龄：17");
        assertThat(value(r, "name")).isNull();
        assertThat(value(r, "age")).isEqualTo("17");
    }

    // ---------- 预处理 ----------

    @Test
    void fullWidthPunctuationNormalizedForMatching() {
        TextRuleParser.Result r = parse("姓名：小明；年龄：17");
        assertThat(value(r, "name")).isEqualTo("小明");
        assertThat(value(r, "age")).isEqualTo("17");
    }
}
