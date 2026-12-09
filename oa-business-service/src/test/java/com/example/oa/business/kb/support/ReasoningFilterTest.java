package com.example.oa.business.kb.support;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 思考去噪（B54）：按句过滤，四类噪声关键词各丢一句，实质分析一句都不能少；
 * 过滤后不足 20 字整段不展示；流式下句子跨 delta 也要攒齐再判。
 */
class ReasoningFilterTest {

    private static final String ANALYSIS = "材料第 1 段给出住宿分级标准。第 2 段讲超标处理。";

    // ---------------------------------------------------------------- 四类关键词

    @Test
    void 字数类句子被丢弃() {
        ReasoningFilter filter = new ReasoningFilter();
        String out = filter.feed("字数≤120。" + ANALYSIS);
        assertEquals(ANALYSIS, out);
        assertEquals(1, filter.droppedSentences());
    }

    @Test
    void 长度类句子被丢弃() {
        ReasoningFilter filter = new ReasoningFilter();
        String out = filter.feed("回答不超过120字，一段话。" + ANALYSIS);
        assertEquals(ANALYSIS, out);
        assertEquals(1, filter.droppedSentences());
    }

    @Test
    void 格式类句子被丢弃() {
        ReasoningFilter filter = new ReasoningFilter();
        String out = filter.feed("注意不要Markdown。" + ANALYSIS);
        assertEquals(ANALYSIS, out);
        assertEquals(1, filter.droppedSentences());
    }

    @Test
    void 依据类句子被丢弃() {
        ReasoningFilter filter = new ReasoningFilter();
        String out = filter.feed("最多2处依据[1]。" + ANALYSIS);
        assertEquals(ANALYSIS, out);
        assertEquals(1, filter.droppedSentences());
    }

    @Test
    void 自检口吻句子被丢弃() {
        ReasoningFilter filter = new ReasoningFilter();
        String out = filter.feed("字数统计：约90字。这样可以。注意不要Markdown。" + ANALYSIS);
        assertEquals(ANALYSIS, out);
        // "字数统计：约90字。" 一句里有两个特征，仍只算一句
        assertEquals(3, filter.droppedSentences());
    }

    @Test
    void 字数自查句被丢弃() {
        // 实测里模型不写"字数"，而是"数一下汉字约80""加标点约100"
        ReasoningFilter filter = new ReasoningFilter();
        String out = filter.feed("数一下汉字约80。加标点约100。" + ANALYSIS);
        assertEquals(ANALYSIS, out);
        assertEquals(2, filter.droppedSentences());
    }

    @Test
    void 丢句后残留的孤儿冒号被清掉() {
        ReasoningFilter filter = new ReasoningFilter();
        String out = filter.feed("数一下汉字约80。: 材料第 1 段讲住宿分级标准，按职级分档。");
        assertEquals("材料第 1 段讲住宿分级标准，按职级分档。", out);
    }

    @Test
    void 单字自我评价句被丢弃() {
        // 实测里剩余噪声只有"符合。""可以。"这类半句，靠 ^ 锚点兜住
        ReasoningFilter filter = new ReasoningFilter();
        String out = filter.feed("回答：按金额分档。" + ANALYSIS + "符合。可以。");
        assertEquals("回答：按金额分档。" + ANALYSIS, out);
        assertEquals(2, filter.droppedSentences());
    }

    // ---------------------------------------------------------------- 不误杀 / 整段丢弃

    @Test
    void 实质分析不被误杀() {
        ReasoningFilter filter = new ReasoningFilter();
        String question = "用户问报销审批人是谁。";
        String out = filter.feed(question + ANALYSIS);
        assertEquals(question + ANALYSIS, out);
        assertEquals(0, filter.droppedSentences());
        assertFalse(filter.suppressed());
    }

    @Test
    void 材料里的金额阈值不算格式约束() {
        // 任务书表格里的"不超过/控制在"是格式约束，但材料里的"不超过2000元"是实质内容，必须留
        ReasoningFilter filter = new ReasoningFilter();
        String content = "分档是：不超过2000元由直属主管审批。超过50000元要总经理。";
        String out = filter.feed(content + "材料第 2 段还写了时限。");
        assertTrue(out.startsWith(content));
        assertEquals(0, filter.droppedSentences());
    }

    @Test
    void 过滤后不足20字整段不展示() {
        ReasoningFilter filter = new ReasoningFilter();
        assertEquals("", filter.feed("字数≤120。"));
        assertEquals("", filter.feed("注意不要Markdown。"));
        assertEquals("", filter.flush());
        assertTrue(filter.suppressed());
        assertEquals(2, filter.droppedSentences());
        assertEquals(0, filter.keptChars());
    }

    @Test
    void 只剩一句短分析也不展示() {
        // "可以简洁列出。"只有 7 个字：宁可没有思考，也不展示被切碎的残句
        ReasoningFilter filter = new ReasoningFilter();
        assertEquals("", filter.feed("字数≤120。可以简洁列出。"));
        assertEquals("", filter.flush());
        assertTrue(filter.suppressed());
    }

    // ---------------------------------------------------------------- 流式行为

    @Test
    void 句子跨多个delta时攒齐再判() {
        ReasoningFilter filter = new ReasoningFilter();
        assertEquals("", filter.feed("字数统"));
        assertEquals("", filter.feed("计：约90字。材料第 1 段讲住宿分级标准，"));
        String out = filter.feed("按职级分档逐级审批。");
        assertEquals("材料第 1 段讲住宿分级标准，按职级分档逐级审批。", out);
        assertEquals(1, filter.droppedSentences());
    }

    @Test
    void 攒够20字才开始外发() {
        ReasoningFilter filter = new ReasoningFilter();
        assertEquals("", filter.feed("用户问报销审批人是谁。"), "只有 11 字，先压着");
        assertEquals(11, filter.keptChars(), "字已经收下，只是没到 20 不放行");
        String out = filter.feed("材料按金额分档，审批人不同。");
        assertEquals("用户问报销审批人是谁。材料按金额分档，审批人不同。", out);
    }

    @Test
    void 连续空白合并() {
        ReasoningFilter filter = new ReasoningFilter();
        String out = filter.feed("材料第 1 段讲住宿分级标准。\n\n\n   材料第 2 段讲超标处理。\n");
        assertEquals("材料第 1 段讲住宿分级标准。 材料第 2 段讲超标处理。", out);
    }

    @Test
    void 空delta不影响判定() {
        ReasoningFilter filter = new ReasoningFilter();
        assertEquals("", filter.feed(""));
        assertEquals("", filter.feed(null));
        assertEquals(ANALYSIS, filter.feed(ANALYSIS));
        assertEquals(0, filter.droppedSentences());
    }

    @Test
    void 无句末标点时flush按整句判() {
        ReasoningFilter filter = new ReasoningFilter();
        assertEquals("", filter.feed("字数"));
        assertEquals("", filter.flush());
        assertTrue(filter.suppressed());
        assertEquals(1, filter.droppedSentences());
    }

    @Test
    void 超长无标点时按整句切出() {
        ReasoningFilter filter = new ReasoningFilter();
        String longNoPunctuation = "材".repeat(ReasoningFilter.SENTENCE_CAP + 10);
        String out = filter.feed(longNoPunctuation);
        assertEquals(ReasoningFilter.SENTENCE_CAP, out.length());
        assertEquals(0, filter.droppedSentences());
    }
}
