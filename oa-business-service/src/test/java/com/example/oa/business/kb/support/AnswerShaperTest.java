package com.example.oa.business.kb.support;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 答案排版收口（B51 / {@code D-21}）：去 Markdown 标记、多段并一段、汉字数与段数量法、
 * 拒答不写长度、{@code [1]} 角标要留住。
 */
class AnswerShaperTest {

    @Test
    void 去Markdown标记并合并为一段() {
        String raw = """
                ## 住宿标准
                - 一线城市每晚 **600 元**以内。
                > 超标部分由个人承担，不予报销。
                """;
        AnswerShaper.Shaped shaped = AnswerShaper.shape(raw);
        assertEquals("住宿标准一线城市每晚 600 元以内。超标部分由个人承担，不予报销。", shaped.text());
        assertEquals(3, shaped.paragraphs());
        assertFalse(shaped.singleParagraph());
    }

    @Test
    void 段数按模型原始输出统计而不是收口后() {
        AnswerShaper.Shaped shaped = AnswerShaper.shape("第一段结论。\n\n第二段补充。\n\n");
        assertEquals(2, shaped.paragraphs());
        assertEquals("第一段结论。第二段补充。", shaped.text());
    }

    @Test
    void 汉字数只数汉字且硬上限160() {
        // 115 个"答" + 标点/数字/5 个汉字 = 120 个汉字，不算超长
        String ok = "答".repeat(115) + "，共 5 个工作日。";
        assertEquals(120, AnswerShaper.hanziCount(ok));
        assertFalse(AnswerShaper.shape(ok).tooLong());

        String tooLong = "答".repeat(161);
        AnswerShaper.Shaped shaped = AnswerShaper.shape(tooLong);
        assertEquals(161, shaped.hanzi());
        assertTrue(shaped.tooLong());
        // 不截断：超长只记 WARN，正文原样保留
        assertEquals(161, shaped.text().length());
    }

    @Test
    void 中文直接拼英文数字之间补空格() {
        AnswerShaper.Shaped shaped = AnswerShaper.shape("上限是 600 元。\n按 PDF 规范执行。");
        assertEquals("上限是 600 元。按 PDF 规范执行。", shaped.text());
    }

    @Test
    void 引用角标保留() {
        AnswerShaper.Shaped shaped = AnswerShaper.shape("超标部分不予报销[1]。");
        assertEquals("超标部分不予报销[1]。", shaped.text());
        assertEquals(8, shaped.hanzi());
    }

    @Test
    void 拒答时不写正文与长度() {
        AnswerShaper.Shaped shaped = AnswerShaper.shape(true, "答".repeat(80));
        assertEquals("", shaped.text());
        assertEquals(0, shaped.hanzi());
        assertEquals(0, shaped.paragraphs());
    }

    @Test
    void 空输入不炸() {
        assertEquals("", AnswerShaper.shape((String) null).text());
        assertEquals(0, AnswerShaper.shape("   \n\n ").paragraphs());
    }
}
