package com.example.oa.ai.controller;

import com.example.oa.ai.client.DeepSeekClient;
import com.example.oa.common.dto.MatchRequest;
import com.example.oa.common.dto.MatchResponse;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 语义配对的解析层测试：不发真实请求，用假客户端固定模型输出。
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

    private MatchController controllerReturning(String json) {
        DeepSeekClient fake = new DeepSeekClient() {
            @Override
            public ChatResult chat(String systemPrompt, String userPrompt) {
                return new ChatResult(json, 120, 30);
            }

            @Override
            public boolean configured() {
                return true;
            }
        };
        return new MatchController(fake);
    }

    @Test
    void 只接受合法候选编号_原文由服务端回填() {
        MatchController controller = controllerReturning("""
                {"matches":[{"field":"consignee","candidate":2,"confidence":0.92},
                            {"field":"consignee","candidate":99}],
                 "unrecognized":["eta"]}
                """);

        MatchResponse response = controller.match(request()).getData();

        assertThat(response.isOk()).isTrue();
        assertThat(response.getMatches()).hasSize(1);
        MatchResponse.Match match = response.getMatches().get(0);
        assertThat(match.getField()).isEqualTo("consignee");
        assertThat(match.getCandidate()).isEqualTo(2);
        // 关键：quote 取候选原文，不采信模型自述
        assertThat(match.getQuote()).isEqualTo("TO THE ORDER OF VITAL SOLUTIONS PTE. LTD");
        assertThat(response.getUnrecognized()).contains("eta");
        assertThat(response.getPromptTokens()).isEqualTo(120);
    }

    @Test
    void 模型返回非法JSON时全部按未识别处理() {
        MatchController controller = controllerReturning("这不是 JSON");

        MatchResponse response = controller.match(request()).getData();

        assertThat(response.isOk()).isFalse();
        assertThat(response.getMatches()).isEmpty();
        assertThat(response.getUnrecognized()).containsExactlyInAnyOrder("consignee", "eta");
    }

    @Test
    void 模型漏掉的字段自动归入未识别_保证名录完整() {
        MatchController controller = controllerReturning("""
                {"matches":[{"field":"eta","candidate":3,"confidence":0.8}],"unrecognized":[]}
                """);

        MatchResponse response = controller.match(request()).getData();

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
                        () -> controllerReturning("{}").match(big))
                .hasMessageContaining("字段过多");
    }
}
