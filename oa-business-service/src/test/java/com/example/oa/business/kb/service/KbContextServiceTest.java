package com.example.oa.business.kb.service;

import com.example.oa.business.kb.client.KbModelClient;
import com.example.oa.business.kb.support.KbModelException;
import com.example.oa.common.dto.KbRewriteRequest;
import com.example.oa.common.dto.KbRewriteResponse;
import com.example.oa.common.dto.KbRound;
import com.example.oa.common.dto.KbSummarizeRequest;
import com.example.oa.common.dto.KbSummarizeResponse;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 多轮编排（B52 / {@code D-22}）：什么时候调改写、失败怎么退、摘要何时压。
 * <p>
 * 用一个假 client 记录调用次数——这几条规则如果只靠真模型验，
 * "没有历史时一次调用都不发"这种要求根本测不出来。
 */
class KbContextServiceTest {

    /** 只覆写两个多轮方法，其余接口不参与本测试 */
    private static class FakeClient extends KbModelClient {
        int rewriteCalls;
        int summarizeCalls;
        String rewritten = "出差住宿超标需要谁审批";
        String summary = "用户关心出差住宿超标怎么报，已确认超标部分不予报销";
        RuntimeException rewriteFailure;
        RuntimeException summaryFailure;

        FakeClient() {
            super("http://localhost:1", 1000, 1000, 1000);
        }

        @Override
        public KbRewriteResponse rewrite(KbRewriteRequest request) {
            rewriteCalls++;
            if (rewriteFailure != null) {
                throw rewriteFailure;
            }
            KbRewriteResponse response = new KbRewriteResponse();
            response.setQuestion(rewritten);
            return response;
        }

        @Override
        public KbSummarizeResponse summarize(KbSummarizeRequest request) {
            summarizeCalls++;
            if (summaryFailure != null) {
                throw summaryFailure;
            }
            KbSummarizeResponse response = new KbSummarizeResponse();
            response.setSummary(summary);
            return response;
        }
    }

    private static List<KbRound> rounds(int count) {
        List<KbRound> list = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            KbRound round = new KbRound();
            round.setQ("问题" + i);
            round.setA("答案" + i);
            list.add(round);
        }
        return list;
    }

    private static KbContextService service(FakeClient client, boolean rewrite, boolean summary) {
        return new KbContextService(client, rewrite, summary);
    }

    @Test
    void 没有历史时一次模型调用都不发() {
        FakeClient client = new FakeClient();
        KbContextService.Plan plan = service(client, true, true).plan("出差住宿超标能报吗", List.of(), null);
        assertEquals(0, client.rewriteCalls);
        assertEquals(0, client.summarizeCalls);
        assertEquals("出差住宿超标能报吗", plan.searchQuestion());
        assertNull(plan.rewrittenQuestion());
        assertEquals(0, plan.usedRounds());
        assertTrue(plan.rounds().isEmpty());
    }

    @Test
    void 有历史时改写并用作检索问题() {
        FakeClient client = new FakeClient();
        KbContextService.Plan plan = service(client, true, true).plan("那要谁批？", rounds(2), "");
        assertEquals(1, client.rewriteCalls);
        assertEquals("出差住宿超标需要谁审批", plan.searchQuestion());
        assertEquals("出差住宿超标需要谁审批", plan.rewrittenQuestion());
        assertEquals(2, plan.usedRounds());
        // 生成侧只带最近 2 轮
        assertEquals(2, plan.rounds().size());
        assertEquals("问题2", plan.rounds().get(1).getQ());
    }

    @Test
    void 改写失败退回原问题且不阻断主链路() {
        FakeClient client = new FakeClient();
        client.rewriteFailure = new KbModelException(KbModelException.Kind.TOTAL_TIMEOUT, "改写超时");
        KbContextService.Plan plan = service(client, true, true).plan("那要谁批？", rounds(2), "");
        assertEquals("那要谁批？", plan.searchQuestion());
        assertNull(plan.rewrittenQuestion());
        // 历史仍然照常带进生成：改写挂了只是少了个"独立问题"，上下文还在
        assertEquals(2, plan.usedRounds());
        assertEquals(2, plan.rounds().size());
    }

    @Test
    void 改写关闭时直接跳过调用() {
        FakeClient client = new FakeClient();
        KbContextService.Plan plan = service(client, false, true).plan("那要谁批？", rounds(2), "");
        assertEquals(0, client.rewriteCalls);
        assertEquals("那要谁批？", plan.searchQuestion());
    }

    @Test
    void 轮数超阈值且无摘要时压一次() {
        FakeClient client = new FakeClient();
        KbContextService.Plan plan = service(client, true, true).plan("那流程多久？", rounds(5), "");
        assertEquals(1, client.summarizeCalls);
        assertTrue(plan.summaryCompressed());
        assertFalse(plan.summary().isBlank());
        assertEquals(5, plan.usedRounds());
    }

    @Test
    void 已有摘要的中间态不重复压() {
        FakeClient client = new FakeClient();
        KbContextService.Plan plan = service(client, true, true)
                .plan("那流程多久？", rounds(5), "用户关心出差住宿超标怎么报");
        assertEquals(0, client.summarizeCalls);
        assertFalse(plan.summaryCompressed());
        assertEquals("用户关心出差住宿超标怎么报", plan.summary());
    }

    @Test
    void 摘要失败保留旧摘要() {
        FakeClient client = new FakeClient();
        client.summaryFailure = new KbModelException(KbModelException.Kind.PARSE_ERROR, "结构不符");
        KbContextService.Plan plan = service(client, true, true)
                .plan("那流程多久？", rounds(6), "旧摘要");
        assertEquals(1, client.summarizeCalls);
        assertFalse(plan.summaryCompressed());
        assertEquals("旧摘要", plan.summary());
    }
}
