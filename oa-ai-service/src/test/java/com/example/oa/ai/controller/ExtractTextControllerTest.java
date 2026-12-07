package com.example.oa.ai.controller;

import com.example.oa.ai.client.DeepSeekClient;
import com.example.oa.common.dto.ExtractTextRequest;
import com.example.oa.common.dto.ExtractTextResponse;
import com.example.oa.common.exception.BusinessException;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * B34/B36：ai 侧文本摘录端点的红线与省钱口径。
 * <p>
 * 只许摘录（值必须是原文子串）、不许编、无 Key/异常都必须返回空列表而不是 500；
 * 输出改紧凑协议后，evidence 由 {@code substring(start,end)} 还原并校验。
 */
class ExtractTextControllerTest {

    private static final String TEXT = "姓名：小明\n电话：0512-12345678";

    private static ExtractTextRequest request() {
        ExtractTextRequest request = new ExtractTextRequest();
        request.setText(TEXT);
        ExtractTextRequest.Field name = new ExtractTextRequest.Field();
        name.setKey("name");
        name.setLabel("姓名");
        ExtractTextRequest.Field phone = new ExtractTextRequest.Field();
        phone.setKey("phone");
        phone.setLabel("电话");
        request.setFields(List.of(name, phone));
        return request;
    }

    /** 按顺序返回预设输出；null 表示这次调用直接抛异常 */
    private static final class FakeClient extends DeepSeekClient {
        private final Deque<String> replies = new ArrayDeque<>();
        private final boolean fail;
        private boolean configured = true;
        final List<Integer> budgets = new ArrayList<>();
        final List<String> prompts = new ArrayList<>();

        FakeClient(String... jsons) {
            this(false, jsons);
        }

        FakeClient(boolean fail, String... jsons) {
            this.fail = fail;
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
            if (fail) {
                throw new BusinessException("模型调用失败（HTTP 500）");
            }
            return new ChatResult(replies.isEmpty() ? "{\"i\":[]}" : replies.poll(), 300, 120);
        }

        @Override
        public boolean configured() {
            return configured;
        }
    }

    @Test
    void noKeyReturnsEmptyWithoutCalling() {
        FakeClient fake = new FakeClient();
        fake.configured = false;
        ExtractTextController controller = new ExtractTextController(fake);

        ExtractTextResponse response = controller.extractText(request()).getData();

        assertThat(response.getItems()).isEmpty();
        assertThat(fake.budgets).isEmpty();
    }

    @Test
    void 偏移还原evidence并校验值在片段内() {
        FakeClient fake = new FakeClient("{\"i\":[[0,\"小明\",95,3,5]]}", "{\"i\":[]}");
        ExtractTextResponse response = new ExtractTextController(fake).extractText(request()).getData();

        assertThat(response.getItems()).hasSize(1);
        ExtractTextResponse.Item item = response.getItems().get(0);
        assertThat(item.getKey()).isEqualTo("name");
        assertThat(item.getValue()).isEqualTo("小明");
        // evidence 是服务端按 [3,5) 定位后扩到整行，不是模型抄的
        assertThat(item.getEvidence()).isEqualTo("姓名：小明");
        assertThat(item.getInferred()).isFalse();
        // 电话没摘到 → 只对缺失字段补一次
        assertThat(fake.budgets).hasSize(2);
        assertThat(fake.prompts.get(1)).contains("phone").doesNotContain("label=姓名");
    }

    @Test
    void 编造的值即使带偏移也被丢弃() {
        FakeClient fake = new FakeClient("{\"i\":[[1,\"0512-99999999\",95,9,22]]}");
        ExtractTextResponse response = new ExtractTextController(fake).extractText(request()).getData();

        assertThat(response.getItems()).isEmpty();
        // 模型明确说没找到（空结果）就不重试
        assertThat(fake.budgets).hasSize(1);
    }

    @Test
    void 偏移不合法时退回服务端定位() {
        FakeClient fake = new FakeClient("{\"i\":[[0,\"小明\",95,-1,-1]]}", "{\"i\":[]}");
        ExtractTextResponse response = new ExtractTextController(fake).extractText(request()).getData();

        assertThat(response.getItems()).hasSize(1);
        assertThat(response.getItems().get(0).getEvidence()).isEqualTo("姓名：小明");
    }

    @Test
    void inf数组标记纯推断条目() {
        FakeClient fake = new FakeClient("{\"i\":[[0,\"小明\",82,3,5]],\"inf\":[0]}", "{\"i\":[]}");
        ExtractTextResponse response = new ExtractTextController(fake).extractText(request()).getData();

        assertThat(response.getItems()).hasSize(1);
        assertThat(response.getItems().get(0).getInferred()).isTrue();
    }

    @Test
    void modelFailureDegradesToEmptyList() {
        FakeClient fake = new FakeClient(true);
        ExtractTextResponse response = new ExtractTextController(fake).extractText(request()).getData();

        assertThat(response.getItems()).isEmpty();
    }

    @Test
    void blankTextIsRejected() {
        ExtractTextController controller = new ExtractTextController(new FakeClient());
        ExtractTextRequest request = request();
        request.setText("  ");

        assertThatThrownBy(() -> controller.extractText(request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("原文为空");
    }

    /** 输出预算口径：clamp(120 + 45 × 字段数, 400, 3000) */
    @Test
    void 输出预算按字段数收紧() {
        assertThat(ExtractTextController.maxTokensFor(1)).isEqualTo(400);
        assertThat(ExtractTextController.maxTokensFor(7)).isEqualTo(435);
        assertThat(ExtractTextController.maxTokensFor(20)).isEqualTo(1020);
        assertThat(ExtractTextController.maxTokensFor(50)).isEqualTo(2370);
    }
}


