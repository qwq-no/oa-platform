package com.example.oa.business.kb.support;

import com.example.oa.common.dto.KbRound;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 多轮上下文口径（B52 / {@code D-22}）：轮数上限、单轮截断、最近 2 轮、历史预算裁剪、
 * 摘要触发条件、改写与摘要的收口。
 * <p>
 * 这里只测纯函数，不启动模型也不连库——所以"超 6 轮只留最近 6 轮"这类规则能被钉死。
 */
class ConversationContextTest {

    private static KbRound round(String q, String a) {
        KbRound round = new KbRound();
        round.setQ(q);
        round.setA(a);
        return round;
    }

    private static List<KbRound> rounds(int count) {
        List<KbRound> list = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            list.add(round("问题" + i, "答案" + i));
        }
        return list;
    }

    // ------------------------------------------------------------------ 规整

    @Test
    void 单轮两侧各截200字() {
        String longQ = "问".repeat(260);
        String longA = "答".repeat(260);
        List<KbRound> clean = ConversationContext.normalize(List.of(round(longQ, longA)));
        assertEquals(ConversationContext.ROUND_CHARS, clean.get(0).getQ().length());
        assertEquals(ConversationContext.ROUND_CHARS, clean.get(0).getA().length());
    }

    @Test
    void 历史超过6轮只留最近6轮() {
        List<KbRound> clean = ConversationContext.normalize(rounds(9));
        assertEquals(ConversationContext.MAX_ROUNDS, clean.size());
        // 留下的是 4..9，最后一个仍是最新的一轮
        assertEquals("问题4", clean.get(0).getQ());
        assertEquals("问题9", clean.get(clean.size() - 1).getQ());
    }

    @Test
    void 空问题与空元素被丢弃() {
        List<KbRound> raw = new ArrayList<>();
        raw.add(null);
        raw.add(round("  ", "答案"));
        raw.add(round("出差住宿超标能报吗", null));
        List<KbRound> clean = ConversationContext.normalize(raw);
        assertEquals(1, clean.size());
        assertEquals("出差住宿超标能报吗", clean.get(0).getQ());
        assertEquals("", clean.get(0).getA());
    }

    @Test
    void 入参为null返回空表() {
        assertTrue(ConversationContext.normalize(null).isEmpty());
        assertTrue(ConversationContext.recent(null).isEmpty());
        assertTrue(ConversationContext.earliest(null, 2).isEmpty());
    }

    // ------------------------------------------------------------------ 取轮次

    @Test
    void 最近两轮与最早两轮() {
        List<KbRound> all = ConversationContext.normalize(rounds(5));
        List<KbRound> recent = ConversationContext.recent(all);
        assertEquals(2, recent.size());
        assertEquals("问题4", recent.get(0).getQ());
        assertEquals("问题5", recent.get(1).getQ());
        List<KbRound> earliest = ConversationContext.earliest(all, 2);
        assertEquals("问题1", earliest.get(0).getQ());
        assertEquals("问题2", earliest.get(1).getQ());
    }

    @Test
    void 不足两轮时全给不报错() {
        List<KbRound> one = ConversationContext.normalize(List.of(round("只有一个问题", "答案")));
        assertEquals(1, ConversationContext.recent(one).size());
        assertEquals(1, ConversationContext.earliest(one, 2).size());
    }

    // ------------------------------------------------------------------ 预算

    @Test
    void 历史超预算从最早的轮开始砍() {
        // 每轮 200 + 200 = 400 字，两轮 800 > 600，必须砍掉最早一轮
        List<KbRound> longRounds = ConversationContext.normalize(List.of(
                round("旧".repeat(200), "旧答".repeat(100)),
                round("新".repeat(200), "新答".repeat(100))));
        List<KbRound> fitted = ConversationContext.fitBudget(longRounds);
        assertEquals(1, fitted.size());
        assertTrue(fitted.get(0).getQ().startsWith("新"));
    }

    @Test
    void 预算内原样保留() {
        List<KbRound> shortRounds = ConversationContext.normalize(rounds(2));
        assertEquals(2, ConversationContext.fitBudget(shortRounds).size());
        assertTrue(ConversationContext.chars(shortRounds) <= ConversationContext.HISTORY_CHARS);
    }

    // ------------------------------------------------------------------ 摘要触发

    @Test
    void 三轮及以下不压摘要() {
        assertFalse(ConversationContext.shouldCompress(3, ""));
        assertFalse(ConversationContext.shouldCompress(3, "旧摘要"));
        assertFalse(ConversationContext.shouldCompress(0, ""));
    }

    @Test
    void 四轮且没有摘要时兜底压一次() {
        assertTrue(ConversationContext.shouldCompress(4, ""));
        assertTrue(ConversationContext.shouldCompress(5, null));
    }

    @Test
    void 已有摘要的中间态不重复压() {
        // 4–5 轮且前端回传了摘要：这批轮次已经压过，不重复进摘要（同一轮不重复压缩）
        assertFalse(ConversationContext.shouldCompress(4, "用户关心出差住宿超标怎么报"));
        assertFalse(ConversationContext.shouldCompress(5, "用户关心出差住宿超标怎么报"));
    }

    @Test
    void 历史到上限时重压一次() {
        // 6 轮 = 前端已经挤掉最早一轮，旧摘要不再覆盖它，必须重压
        assertTrue(ConversationContext.shouldCompress(6, "用户关心出差住宿超标怎么报"));
    }

    // ------------------------------------------------------------------ 收口

    @Test
    void 改写结果去前缀并截80字() {
        assertEquals("出差住宿超标需要谁审批",
                ConversationContext.cleanRewrite("改写后：出差住宿超标需要谁审批"));
        assertEquals(80, ConversationContext.cleanRewrite("问".repeat(120)).length());
        assertEquals("", ConversationContext.cleanRewrite(null));
    }

    @Test
    void 摘要截120字() {
        assertEquals(120, ConversationContext.cleanSummary("摘".repeat(200)).length());
        assertEquals("用户关心报销时限", ConversationContext.cleanSummary("  用户关心报销时限  "));
    }

    @Test
    void 摘要超长时优先切在句末() {
        // 前 118 字是句子 + 第 120 字附近有句号：切在句号上，不留半句
        String text = "甲".repeat(110) + "。" + "乙".repeat(30);
        String summary = ConversationContext.cleanSummary(text);
        assertEquals(111, summary.length());
        assertTrue(summary.endsWith("。"));
    }
}
