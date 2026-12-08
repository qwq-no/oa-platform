package com.example.oa.ai.kb;

import com.example.oa.common.dto.KbAnswerRequest;
import com.example.oa.common.dto.KbRound;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 生成侧的多轮上下文（B52）：历史只留最近 2 轮、单轮截 200 字，
 * 以及<b>单轮提示词必须逐字不变</b>——这是"单轮回归与 B51 一致"的守门条件。
 */
class KbAnswerContextTest {

    private static KbRound round(String q, String a) {
        KbRound round = new KbRound();
        round.setQ(q);
        round.setA(a);
        return round;
    }

    @Test
    void 没有历史时系统提示词逐字不变() {
        String base = "BASE-PROMPT";
        assertEquals(base, KbAnswerController.system(base, List.of()));
    }

    @Test
    void 有历史时追加只读指代的约束() {
        String prompt = KbAnswerController.system("BASE-PROMPT",
                List.of(round("出差住宿超标能报吗", "不能")));
        assertTrue(prompt.startsWith("BASE-PROMPT"));
        assertTrue(prompt.contains("<对话历史>"));
        assertTrue(prompt.contains("事实与结论仍然只能来自"));
    }

    @Test
    void 历史只留最近两轮() {
        List<KbRound> raw = new ArrayList<>();
        for (int i = 1; i <= 4; i++) {
            raw.add(round("问题" + i, "答案" + i));
        }
        KbAnswerRequest request = new KbAnswerRequest();
        request.setHistory(raw);
        List<KbRound> clean = KbAnswerController.cleanHistory(request);
        assertEquals(2, clean.size());
        assertEquals("问题3", clean.get(0).getQ());
        assertEquals("问题4", clean.get(1).getQ());
    }

    @Test
    void 历史单轮两侧各截200字并丢弃空问题() {
        KbAnswerRequest request = new KbAnswerRequest();
        List<KbRound> raw = new ArrayList<>();
        raw.add(round("  ", "只有答案"));
        raw.add(round("问".repeat(260), "答".repeat(260)));
        request.setHistory(raw);
        List<KbRound> clean = KbAnswerController.cleanHistory(request);
        assertEquals(1, clean.size());
        assertEquals(200, clean.get(0).getQ().length());
        assertEquals(200, clean.get(0).getA().length());
    }

    @Test
    void 没有历史时带历史的提示词不出现历史块() {
        KbAnswerRequest request = new KbAnswerRequest();
        request.setSummary("");
        assertTrue(KbAnswerController.cleanHistory(request).isEmpty());
        assertFalse(KbAnswerController.system("BASE", KbAnswerController.cleanHistory(request))
                .contains("<对话历史>"));
    }
}
