package com.example.oa.ai.controller;

import com.example.oa.ai.client.DeepSeekClient;
import com.example.oa.common.dto.MatchRequest;
import com.example.oa.common.dto.MatchResponse;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 语义配对的解析层测试（B36 紧凑协议）：
 * 模型只回 {@code {"m":[[字段序号,候选序号,置信度]]}}，原文由服务端按候选回填。
 */
class MatchControllerTest {

    private MatchRequest request() {
        MatchRequest request = new MatchRequest();

        MatchRequest.FieldDef consignee = new MatchRequest.FieldDef();
        consignee.setKey("consignee");
        consignee.setLabel("收货人");
        consignee.setSynonyms(new ArrayList<>(List.of("Consignee", "To the Order of")));

        MatchRequest.FieldDef eta = new MatchRequest.FieldDef();
        eta.setKey("eta");
        eta.setLabel("到港日期");

        request.getFields().add(consignee);
        request.getFields().add(eta);

        for (int i = 1; i <= 3; i++) {
            MatchRequest.Candidate c = new MatchRequest.Candidate();
            c.setId(i);
            c.setText(switch (i) {
                case 1 -> "SHIPPER: APRIL FINE PAPER";
                case 2 -> "TO THE ORDER OF VITAL SOLUTIONS PTE. LTD";
                default -> "PORT OF DISCHARGE: MOMBASA";
            });
            request.getCandidates().add(c);
        }
        return request;
    }

    /** 按顺序返回预设输出，并记录预算与提示词 */
    private static final class FakeClient extends DeepSeekClient {
        private final Deque<String> replies = new ArrayDeque<>();
        final List<Integer> budgets = new ArrayList<>();
        final List<String> prompts = new ArrayList<>();

        FakeClient(String... jsons) {
            replies.addAll(List.of(jsons));
        }

        @Override
        public ChatResult chat(String systemPrompt, String userPrompt) {
            return chat(systemPrompt, userPrompt, DEFAULT_MAX_TOKENS);
        }

        @Override
        public ChatResult chat(String systemPrompt, String userPrompt, int maxTokens) {
            budgets.add(maxTokens);
            prompts.add(userPrompt);
            return new ChatResult(replies.isEmpty() ? "{\"m\":[]}" : replies.poll(), 120, 30);
        }

        @Override
        public boolean configured() {
            return true;
        }
    }

    @Test
    void 紧凑输出按序号回填字段与候选() {
        FakeClient fake = new FakeClient("{\"m\":[[0,1,0.92],[1,2,0.8]]}");
        MatchResponse response = new MatchController(fake).match(request()).getData();

        assertThat(response.isOk()).isTrue();
        assertThat(response.getMatches()).hasSize(2);
        MatchResponse.Match first = response.getMatches().get(0);
        assertThat(first.getField()).isEqualTo("consignee");
        // 候选序号 1 对应请求里的第二个候选（id=2），原文由服务端回填
        assertThat(first.getCandidate()).isEqualTo(2);
        assertThat(first.getQuote()).isEqualTo("TO THE ORDER OF VITAL SOLUTIONS PTE. LTD");
        assertThat(first.getConfidence()).isEqualTo(0.92);
        assertThat(response.getUnrecognized()).isEmpty();
        // 一次就配齐，不重试
        assertThat(fake.budgets).hasSize(1);
    }

    @Test
    void 越界序号被丢弃_只对未配上的字段补一次() {
        FakeClient fake = new FakeClient(
                "{\"m\":[[0,1,0.92],[1,99,0.9]]}",
                "{\"m\":[[0,2,0.7]]}");
        MatchResponse response = new MatchController(fake).match(request()).getData();

        assertThat(response.getMatches()).hasSize(2);
        assertThat(response.getMatches().get(1).getField()).isEqualTo("eta");
        assertThat(response.getMatches().get(1).getCandidate()).isEqualTo(3);
        assertThat(response.getUnrecognized()).isEmpty();
        assertThat(fake.budgets).hasSize(2);
        // 第二次只送未配上的字段（eta）
        assertThat(fake.prompts.get(1)).contains("eta").doesNotContain("consignee");
    }

    @Test
    void 置信度低于阈值算未识别且不再重试() {
        FakeClient fake = new FakeClient("{\"m\":[[0,1,0.5]]}");
        MatchResponse response = new MatchController(fake).match(request()).getData();

        assertThat(response.getMatches()).isEmpty();
        assertThat(response.getUnrecognized()).containsExactlyInAnyOrder("consignee", "eta");
        // 模型明确说没配上（空结果），不重复花钱
        assertThat(fake.budgets).hasSize(1);
    }

    @Test
    void 模型返回非法JSON时全部按未识别处理() {
        FakeClient fake = new FakeClient("这不是 JSON", "{\"m\":[]}");
        MatchResponse response = new MatchController(fake).match(request()).getData();

        // 第一次输出坏掉、补一次成功（虽然是空结果）：ok 以"至少有一次解析成功"为准
        assertThat(response.isOk()).isTrue();
        assertThat(response.getMatches()).isEmpty();
        assertThat(response.getUnrecognized()).containsExactlyInAnyOrder("consignee", "eta");
        assertThat(fake.budgets).hasSize(2);
    }

    @Test
    void 模型漏掉的字段自动归入未识别_保证名录完整() {
        FakeClient fake = new FakeClient("{\"m\":[[1,2,0.8]]}");
        MatchResponse response = new MatchController(fake).match(request()).getData();

        assertThat(response.getMatches()).hasSize(1);
        assertThat(response.getUnrecognized()).contains("consignee");
    }

    @Test
    void 字段或候选超限时拒绝调用() {
        MatchRequest big = new MatchRequest();
        for (int i = 0; i < 41; i++) {
            MatchRequest.FieldDef f = new MatchRequest.FieldDef();
            f.setKey("f" + i);
            big.getFields().add(f);
        }
        MatchRequest.Candidate c = new MatchRequest.Candidate();
        c.setId(1);
        c.setText("x");
        big.getCandidates().add(c);

        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> new MatchController(new FakeClient("{}")).match(big))
                .hasMessageContaining("字段过多");
    }

    /** 输出预算口径：clamp(120 + 20 × 字段数, 400, 3000) */
    @Test
    void 输出预算按字段数收紧() {
        assertThat(MatchController.maxTokensFor(1)).isEqualTo(400);
        assertThat(MatchController.maxTokensFor(10)).isEqualTo(400);
        assertThat(MatchController.maxTokensFor(20)).isEqualTo(520);
        assertThat(MatchController.maxTokensFor(40)).isEqualTo(920);
    }
}
