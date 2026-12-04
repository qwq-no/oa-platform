package com.example.oa.ai.controller;

import com.example.oa.ai.client.DeepSeekClient;
import com.example.oa.common.dto.SuggestKeysRequest;
import com.example.oa.common.dto.SuggestKeysResponse;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 英文键建议的解析与降级测试（B23）：不发真实请求，用假客户端固定模型输出。
 * <p>
 * 重点不是"模型会不会命名"，而是"模型乱说时服务端能不能挡住"：
 * 非法键、超长字段、低置信度、未配置 Key 四种情况都必须安全。
 */
class SuggestKeysControllerTest {

    private SuggestKeysRequest request(String... labels) {
        SuggestKeysRequest request = new SuggestKeysRequest();
        request.setLabels(new ArrayList<>(List.of(labels)));
        request.setExistingKeys(new ArrayList<>(List.of("contractNo", "vessel")));
        return request;
    }

    private SuggestKeysController controllerReturning(boolean configured, String json) {
        DeepSeekClient fake = new DeepSeekClient() {
            @Override
            public ChatResult chat(String systemPrompt, String userPrompt) {
                return new ChatResult(json, 100, 40);
            }

            @Override
            public boolean configured() {
                return configured;
            }
        };
        return new SuggestKeysController(fake);
    }

    @Test
    void 正常返回并清洗非法键() {
        String json = """
                {"suggestions":[
                  {"label":"学生姓名","keyEn":"StudentName","labelZh":"学生姓名","aliases":["姓名","Name"],"confidence":92},
                  {"label":"学号","keyEn":"1bad key","labelZh":"学号","aliases":[],"confidence":95},
                  {"label":"班级","keyEn":"class_name","labelZh":"班级","aliases":[],"confidence":90},
                  {"label":"指导教师","keyEn":"teacherName","labelZh":"","aliases":[],"confidence":88}
                ]}
                """;
        SuggestKeysResponse response = controllerReturning(true, json)
                .suggestKeys(request("学生姓名", "学号", "班级", "指导教师")).getData();

        // 合法条目保留并转成小驼峰；非法键（数字开头、下划线）被丢弃
        assertThat(response.getSuggestions()).extracting(SuggestKeysResponse.Suggestion::getKeyEn)
                .containsExactly("studentName", "teacherName");
        SuggestKeysResponse.Suggestion first = response.getSuggestions().get(0);
        assertThat(first.getLabel()).isEqualTo("学生姓名");
        assertThat(first.getAliases()).containsExactly("姓名", "Name");
        assertThat(first.getConfidence()).isEqualTo(92);
        // labelZh 为空时回填标签本身，不丢条目
        assertThat(response.getSuggestions().get(1).getLabelZh()).isEqualTo("指导教师");
    }

    @Test
    void 低置信度条目被丢弃() {
        String json = """
                {"suggestions":[
                  {"label":"备注","keyEn":"remark","labelZh":"备注","aliases":[],"confidence":79},
                  {"label":"班级","keyEn":"className","labelZh":"班级","aliases":[],"confidence":80}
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
                  {"label":"不存在的标签","keyEn":"ghost","labelZh":"幽灵","aliases":[],"confidence":99},
                  {"label":"班级","keyEn":"className","labelZh":"班级","aliases":[],"confidence":90},
                  {"label":"学生姓名","keyEn":"className","labelZh":"学生姓名","aliases":[],"confidence":90}
                ]}
                """;
        SuggestKeysResponse response = controllerReturning(true, json)
                .suggestKeys(request("班级", "学生姓名")).getData();

        // 只保留请求里真实存在的标签，且同一个英文键不重复采纳
        assertThat(response.getSuggestions()).hasSize(1);
        assertThat(response.getSuggestions().get(0).getLabel()).isEqualTo("班级");
        assertThat(response.getSuggestions().get(0).getKeyEn()).isEqualTo("className");
    }
}
