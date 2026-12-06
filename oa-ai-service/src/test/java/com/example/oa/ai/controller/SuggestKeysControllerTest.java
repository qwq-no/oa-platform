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
 * 英文键建议的解析与降级测试（B23，含 2026-12-04 返工）：
 * 不发真实请求，用假客户端固定模型输出。
 * <p>
 * 重点不是"模型会不会命名"，而是"模型乱说/输出被截断时服务端能不能兜住"：
 * 非法键、超长字段、低置信度、未配置 Key、输出截断后对半重试，五种情况都必须安全。
 * 返工口径：<b>不产出别名</b>，所以响应里只有 labelZh 与 keyEn。
 */
class SuggestKeysControllerTest {

    private SuggestKeysRequest request(String... labels) {
        SuggestKeysRequest request = new SuggestKeysRequest();
        request.setLabels(new ArrayList<>(List.of(labels)));
        request.setExistingKeys(new ArrayList<>(List.of("contractNo", "vessel")));
        return request;
    }

    /** 按调用序号返回不同输出，并记录每次请求的输出预算 */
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
    void 正常返回并清洗非法键() {
        String json = """
                {"suggestions":[
                  {"label":"学生姓名","keyEn":"StudentName","labelZh":"学生姓名","confidence":92},
                  {"label":"学号","keyEn":"1bad key","labelZh":"学号","confidence":95},
                  {"label":"班级","keyEn":"class_name","labelZh":"班级","confidence":90},
                  {"label":"指导教师","keyEn":"teacherName","labelZh":"","confidence":88}
                ]}
                """;
        SuggestKeysResponse response = controllerReturning(true, json)
                .suggestKeys(request("学生姓名", "学号", "班级", "指导教师")).getData();

        // 合法条目保留并转成小驼峰；非法键（数字开头、下划线）被丢弃
        assertThat(response.getSuggestions()).extracting(SuggestKeysResponse.Suggestion::getKeyEn)
                .containsExactly("studentName", "teacherName");
        SuggestKeysResponse.Suggestion first = response.getSuggestions().get(0);
        assertThat(first.getLabel()).isEqualTo("学生姓名");
        assertThat(first.getLabelZh()).isEqualTo("学生姓名");
        assertThat(first.getConfidence()).isEqualTo(92);
        // labelZh 为空时回填标签本身，不丢条目
        assertThat(response.getSuggestions().get(1).getLabelZh()).isEqualTo("指导教师");
    }

    @Test
    void 低置信度条目被丢弃() {
        String json = """
                {"suggestions":[
                  {"label":"备注","keyEn":"remark","labelZh":"备注","confidence":79},
                  {"label":"班级","keyEn":"className","labelZh":"班级","confidence":80}
                ]}
                """;
        SuggestKeysResponse response = controllerReturning(true, json)
                .suggestKeys(request("备注", "班级")).getData();

        assertThat(response.getSuggestions()).hasSize(1);
        assertThat(response.getSuggestions().get(0).getLabel()).isEqualTo("班级");
        assertThat(response.getSuggestions().get(0).getConfidence()).isEqualTo(80);
    }

    @Test
    void 未配置Key时返回空建议不抛异常() {
        SuggestKeysController controller = controllerReturning(false, "{}");
        SuggestKeysResponse response = controller.suggestKeys(request("学生姓名")).getData();

        assertThat(response.getSuggestions()).isEmpty();
        assertThat(controller.keyConfigured()).isFalse();
    }

    @Test
    void 模型编造标签与重复键都被丢弃() {
        String json = """
                {"suggestions":[
                  {"label":"不存在的标签","keyEn":"ghost","labelZh":"幽灵","confidence":99},
                  {"label":"班级","keyEn":"className","labelZh":"班级","confidence":90},
                  {"label":"学生姓名","keyEn":"className","labelZh":"学生姓名","confidence":90}
                ]}
                """;
        SuggestKeysResponse response = controllerReturning(true, json)
                .suggestKeys(request("班级", "学生姓名")).getData();

        // 只保留请求里真实存在的标签，且同一个英文键不重复采纳
        assertThat(response.getSuggestions()).hasSize(1);
        assertThat(response.getSuggestions().get(0).getLabel()).isEqualTo("班级");
        assertThat(response.getSuggestions().get(0).getKeyEn()).isEqualTo("className");
    }

    /**
     * 返工问题 1 的回归：输出被截断（JSON 不完整）时整批丢弃是错的。
     * 期望：对半再试一次，两半的结果合并；三次调用都用放大后的预算。
     */
    @Test
    void 输出被截断时对半重试并合并() {
        String truncated = "{\"suggestions\":[{\"label\":\"甲一\",\"keyEn\":\"alpha\"";
        String firstHalf = """
                {"suggestions":[
                  {"label":"甲一","keyEn":"alpha","labelZh":"甲一","confidence":90},
                  {"label":"甲二","keyEn":"beta","labelZh":"甲二","confidence":90},
                  {"label":"甲三","keyEn":"gamma","labelZh":"甲三","confidence":90}
                ]}
                """;
        String secondHalf = """
                {"suggestions":[
                  {"label":"甲四","keyEn":"delta","labelZh":"甲四","confidence":90},
                  {"label":"甲五","keyEn":"epsilon","labelZh":"甲五","confidence":90},
                  {"label":"甲六","keyEn":"zeta","labelZh":"甲六","confidence":90}
                ]}
                """;
        FakeClient fake = new FakeClient(true,
                i -> i == 0 ? truncated : (i == 1 ? firstHalf : secondHalf));
        SuggestKeysController controller = new SuggestKeysController(fake);

        SuggestKeysResponse response = controller
                .suggestKeys(request("甲一", "甲二", "甲三", "甲四", "甲五", "甲六")).getData();

        assertThat(response.getSuggestions()).hasSize(6);
        assertThat(response.getSuggestions()).extracting(SuggestKeysResponse.Suggestion::getKeyEn)
                .containsExactly("alpha", "beta", "gamma", "delta", "epsilon", "zeta");
        // 1 次整批 + 2 次半批；预算都不低于 1200（旧值 900 会截断）
        assertThat(fake.budgets).hasSize(3).allMatch(tokens -> tokens >= 1200);
        assertThat(fake.budgets.get(0)).isEqualTo(SuggestKeysController.maxTokensFor(6));
    }

    /** 返工问题 2 的配套：预算必须随标签数放大，不能再写死 900。 */
    @Test
    void 输出预算随标签数放大() {
        FakeClient fake = new FakeClient(true, i -> "{\"suggestions\":[]}");
        SuggestKeysController controller = new SuggestKeysController(fake);

        controller.suggestKeys(request("a1", "a2", "a3", "a4", "a5", "a6")).getData();
        controller.suggestKeys(request("b1", "b2", "b3", "b4", "b5", "b6", "b7", "b8",
                "b9", "b10", "b11", "b12", "b13", "b14", "b15", "b16", "b17", "b18",
                "b19", "b20")).getData();

        assertThat(fake.budgets.get(0)).isEqualTo(1200);
        assertThat(fake.budgets.get(1)).isEqualTo(3200);
        // `/match` 等旧调用方仍是 900，返工只放宽 suggest-keys
        assertThat(DeepSeekClient.DEFAULT_MAX_TOKENS).isEqualTo(900);
    }
}
