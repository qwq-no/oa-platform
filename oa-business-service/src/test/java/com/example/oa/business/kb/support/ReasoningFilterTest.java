package com.example.oa.business.kb.support;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 思考去噪（B51）：只丢"复述提示词"的首句，后面的分析一个字都不能丢；
 * 流式下首句会跨多个 delta，必须攒齐再判。
 */
class ReasoningFilterTest {

    @Test
    void 首句复述提示词时丢弃该句() {
        ReasoningFilter filter = new ReasoningFilter();
        String out = filter.feed("我们需要回答中文不超过400字，直接正文，不输出JSON/markdown标题。要依据材料分析。");
        assertEquals("要依据材料分析。", out);
        assertTrue(filter.droppedFirst());
    }

    @Test
    void 首句跨多个delta时攒齐再判() {
        ReasoningFilter filter = new ReasoningFilter();
        assertEquals("", filter.feed("我们需要回答中文不超"));
        assertEquals("", filter.feed("过120个汉字，要求一段话。"));
        assertEquals("材料第 1 段讲住宿分级。", filter.feed("材料第 1 段讲住宿分级。"));
        assertTrue(filter.droppedFirst());
    }

    @Test
    void 不该丢的分析不会被丢() {
        ReasoningFilter filter = new ReasoningFilter();
        String first = "材料里第 1 段给出了住宿分级标准。";
        assertEquals(first, filter.feed(first));
        assertFalse(filter.droppedFirst());
        // 判定之后一律原样透传
        assertEquals("第 2 段讲超标处理。", filter.feed("第 2 段讲超标处理。"));
    }

    @Test
    void 没等到句末标点时flush透传残余() {
        ReasoningFilter filter = new ReasoningFilter();
        assertEquals("", filter.feed("问题是出差住宿超标能不能报销"));
        assertEquals("问题是出差住宿超标能不能报销", filter.flush());
        assertFalse(filter.droppedFirst());
    }

    @Test
    void flush时命中特征词则丢弃() {
        ReasoningFilter filter = new ReasoningFilter();
        assertEquals("", filter.feed("要求：直接正文"));
        assertEquals("", filter.flush());
        assertTrue(filter.droppedFirst());
    }

    @Test
    void 超长无句末标点时按整段判定() {
        ReasoningFilter filter = new ReasoningFilter();
        String longNoPunctuation = "不".repeat(ReasoningFilter.MAX_HOLD + 5);
        // 攒到上限还没句号：整段判定（不含特征词）→ 原样交出，并结束判定
        assertEquals(longNoPunctuation, filter.feed(longNoPunctuation));
        assertFalse(filter.droppedFirst());
        assertEquals("后续分析照常透传。", filter.feed("后续分析照常透传。"));
    }

    @Test
    void 空delta不影响判定() {
        ReasoningFilter filter = new ReasoningFilter();
        assertEquals("", filter.feed(""));
        assertEquals("", filter.feed(null));
        assertEquals("结论一句话。", filter.feed("结论一句话。"));
        assertFalse(filter.droppedFirst());
    }
}
