package com.example.oa.ai.controller;

import com.example.oa.ai.client.DeepSeekClient;
import com.example.oa.common.dto.SuggestKeysRequest;
import com.example.oa.common.dto.SuggestKeysResponse;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntFunction;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 字段键建议的解析与降级测试（B23 → B36 紧凑协议）。
 * <p>
 * 重点不是"模型会不会命名"，而是"模型乱说/输出被截断时服务端能不能兜住"：
 * 越界序号、非法键、与标签同名的键、低置信度、未配置 Key、输出截断后只补缺失项，都必须安全。
 * B36 口径：模型只回 {@code {"s":[[序号,"键",置信度]]}}，标签/中文名由服务端回填；
 * 键允许英文小驼峰或纯中文，但不得与标签相同。
 */
class SuggestKeysControllerTest {

    private SuggestKeysRequest request(String... labels) {
        SuggestKeysRequest request = new SuggestKeysRequest();
        request.setLabels(new ArrayList<>(List.of(labels)));
        request.setExistingKeys(new ArrayList<>(List.of("contractNo", "vessel")));
        return request;
    }

    /** 按调用序号返回不同输出，并记录每次请求的预算与提示词 */
    private static final class FakeClient extends DeepSeekClient {
        private final boolean configured;
        private final IntFunction<String> responder;
        final List<Integer> budgets = new ArrayList<>();
        final List<String> prompts = new ArrayList<>();

        FakeClient(boolean configured, IntFunction<String> responder) {
            this.configured = configured;
            this.responder = responder;
        }

        @Override
        public ChatResult chat(String systemPrompt, String userPrompt) {
            return chat(systemPrompt, userPrompt, DEFAULT_MAX_TOKENS);
        }

        @Override
        public ChatResult chat(String systemPrompt, String userPrompt, int maxTokens) {
            budgets.add(maxTokens);
            prompts.add(userPrompt);
            return new ChatResult(responder.apply(budgets.size() - 1), 100, 40);
        }

        @Override
        public boolean configured() {
            return configured;
        }
    }

    private SuggestKeysController controllerReturning(boolean configured, String json) {
        return new SuggestKeysController(new FakeClient(configured, i -> json));
    }

    @Test
    void 紧凑输出按序号回填标签与中文名() {
        String json = """
                {"s":[[0,"StudentName",92],[3,"teacherName",88]]}
                """;
        SuggestKeysResponse response = controllerReturning(true, json)
                .suggestKeys(request("学生姓名", "学号", "班级", "指导教师")).getData();

        assertThat(response.getSuggestions()).extracting(SuggestKeysResponse.Suggestion::getKeyEn)
                .containsExactly("studentName", "teacherName");
        SuggestKeysResponse.Suggestion first = response.getSuggestions().get(0);
        // 标签由服务端按序号回填，中文名也不再让模型复述
        assertThat(first.getLabel()).isEqualTo("学生姓名");
        assertThat(first.getLabelZh()).isEqualTo("学生姓名");
        assertThat(first.getConfidence()).isEqualTo(92);
        assertThat(response.getSuggestions().get(1).getLabel()).isEqualTo("指导教师");
    }

    @Test
    void 序号越界_非法键_低置信度_重复键都被丢弃() {
        String json = """
                {"s":[[9,"ghost",99],[0,"1bad key",95],[1,"class_name",90],
                      [2,"remark",79],[3,"className",90]]}
                """;
        SuggestKeysResponse response = controllerReturning(true, json)
                .suggestKeys(request("学生姓名", "学号", "班级", "指导教师")).getData();

        // 只有 指导教师 那条合法：序号 3、键 className
        assertThat(response.getSuggestions()).hasSize(1);
        assertThat(response.getSuggestions().get(0).getLabel()).isEqualTo("指导教师");
        assertThat(response.getSuggestions().get(0).getKeyEn()).isEqualTo("className");
    }

    @Test
    void 键允许中文但不得与标签相同() {
        // 英文标签要中文键；中文标签给的键与标签同名则丢弃
        String json = """
                {"s":[[0,"船名",95],[1,"学号",90]]}
                """;
        SuggestKeysResponse response = controllerReturning(true, json)
                .suggestKeys(request("Vessel", "学号")).getData();

        assertThat(response.getSuggestions()).hasSize(1);
        assertThat(response.getSuggestions().get(0).getKeyEn()).isEqualTo("船名");
        assertThat(response.getSuggestions().get(0).getLabel()).isEqualTo("Vessel");
        assertThat(SuggestKeysController.normalizeKey("学号", "学号")).isNull();
        assertThat(SuggestKeysController.normalizeKey("vessel_name", "船名")).isNull();
        assertThat(SuggestKeysController.normalizeKey("overlongkeynameoverlongkeynamexxx", "船名")).isNull();
    }

    @Test
    void 未配置Key时返回空建议不抛异常() {
        FakeClient fake = new FakeClient(false, i -> "{}");
        SuggestKeysController controller = new SuggestKeysController(fake);
        SuggestKeysResponse response = controller.suggestKeys(request("学生姓名")).getData();

        assertThat(response.getSuggestions()).isEmpty();
        assertThat(controller.keyConfigured()).isFalse();
        assertThat(fake.budgets).isEmpty();
    }

    /**
     * B36 的省钱口径：输出被截断时不再整批对半重试，
     * 只把缺失的标签再送一次（合计 2 次调用），预算翻倍。
     */
    @Test
    void 输出被截断时只补缺失项且总调用不超过两次() {
        String truncated = "{\"s\":[[0,\"alpha\"";
        String second = """
                {"s":[[0,"beta",90],[1,"gamma",90]]}
                """;
        FakeClient fake = new FakeClient(true, i -> i == 0 ? truncated : second);
        SuggestKeysController controller = new SuggestKeysController(fake);

        SuggestKeysResponse response = controller
                .suggestKeys(request("甲一", "甲二", "甲三")).getData();

        assertThat(response.getSuggestions()).extracting(SuggestKeysResponse.Suggestion::getKeyEn)
                .containsExactly("beta", "gamma");
        assertThat(fake.budgets).hasSize(2);
        assertThat(fake.budgets.get(0)).isEqualTo(SuggestKeysController.maxTokensFor(3));
        assertThat(fake.budgets.get(1)).isEqualTo(com.example.oa.ai.support.TokenBudget
                .doubled(SuggestKeysController.maxTokensFor(3)));
        // 第一次整批坏掉 → 第二次仍然是整批（缺的是全部）
        assertThat(fake.prompts.get(1)).contains("甲二").contains("甲三");
    }

    /** 只缺一部分时，也不重发已经拿到的标签 */
    @Test
    void 只对缺失标签重试() {
        String first = """
                {"s":[[0,"alpha",90]]}
                """;
        String second = """
                {"s":[[0,"beta",90]]}
                """;
        FakeClient fake = new FakeClient(true, i -> i == 0 ? first : second);
        SuggestKeysController controller = new SuggestKeysController(fake);

        SuggestKeysResponse response = controller.suggestKeys(request("甲一", "甲二")).getData();

        assertThat(response.getSuggestions()).extracting(SuggestKeysResponse.Suggestion::getLabel)
                .containsExactly("甲一", "甲二");
        assertThat(fake.prompts).hasSize(2);
        assertThat(fake.prompts.get(1)).doesNotContain("甲一").contains("甲二");
    }

    /** 已有键要送给模型（B36 任务 7：减少键名漂移） */
    @Test
    void 已有键进入提示词() {
        FakeClient fake = new FakeClient(true, i -> "{\"s\":[]}");
        new SuggestKeysController(fake).suggestKeys(request("甲一")).getData();

        assertThat(fake.prompts.get(0)).contains("- contractNo").contains("- vessel");
    }

    /** 输出预算口径：clamp(120 + 24 × 标签数, 400, 3000) */
    @Test
    void 输出预算按标签数收紧() {
        assertThat(SuggestKeysController.maxTokensFor(1)).isEqualTo(400);
        assertThat(SuggestKeysController.maxTokensFor(3)).isEqualTo(400);
        assertThat(SuggestKeysController.maxTokensFor(6)).isEqualTo(400);
        assertThat(SuggestKeysController.maxTokensFor(20)).isEqualTo(600);
        assertThat(SuggestKeysController.maxTokensFor(50)).isEqualTo(1320);
    }

    /** 合法 JSON 但没有 s 数组 = 这批没建议，不当故障重试 */
    @Test
    void 空对象不触发重试() {
        FakeClient fake = new FakeClient(true, i -> "{}");
        SuggestKeysResponse response = new SuggestKeysController(fake)
                .suggestKeys(request("甲一", "甲二")).getData();

        assertThat(response.getSuggestions()).isEmpty();
        assertThat(fake.budgets).hasSize(1);
    }
}

