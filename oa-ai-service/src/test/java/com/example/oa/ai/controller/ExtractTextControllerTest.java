package com.example.oa.ai.controller;

import com.example.oa.ai.client.DeepSeekClient;
import com.example.oa.common.dto.ExtractTextRequest;
import com.example.oa.common.dto.ExtractTextResponse;
import com.example.oa.common.exception.BusinessException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * B34：ai 侧文本摘录端点的三条红线。
 * <p>
 * 只许摘录（值必须是原文子串）、不许编、无 Key/异常都必须返回空列表而不是 500。
 */
class ExtractTextControllerTest {

    private static final String TEXT = "姓名：小明\n电话是0512-12345678";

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

    @Test
    void noKeyReturnsEmptyWithoutCalling() {
        DeepSeekClient client = mock(DeepSeekClient.class);
        when(client.configured()).thenReturn(false);
        ExtractTextController controller = new ExtractTextController(client);

        ExtractTextResponse response = controller.extractText(request()).getData();

        assertThat(response.getItems()).isEmpty();
        verify(client, never()).chat(anyString(), anyString(), anyInt());
    }

    @Test
    void fabricatedAndUnknownValuesAreDropped() {
        DeepSeekClient client = mock(DeepSeekClient.class);
        when(client.configured()).thenReturn(true);
        when(client.chat(anyString(), anyString(), anyInt())).thenReturn(new DeepSeekClient.ChatResult("""
                {"items":[
                  {"key":"name","value":"小明","confidence":95,"evidence":"姓名：小明"},
                  {"key":"phone","value":"0512-99999999","confidence":95,"evidence":"电话是0512-12345678"},
                  {"key":"ghost","value":"小明","confidence":95,"evidence":"姓名：小明"}
                ]}""", 100, 40));
        ExtractTextController controller = new ExtractTextController(client);

        ExtractTextResponse response = controller.extractText(request()).getData();

        assertThat(response.getItems()).hasSize(1);
        assertThat(response.getItems().get(0).getKey()).isEqualTo("name");
        assertThat(response.getItems().get(0).getValue()).isEqualTo("小明");
    }

    @Test
    void modelFailureDegradesToEmptyList() {
        DeepSeekClient client = mock(DeepSeekClient.class);
        when(client.configured()).thenReturn(true);
        when(client.chat(anyString(), anyString(), anyInt()))
                .thenThrow(new BusinessException("模型调用失败（HTTP 500）"));
        ExtractTextController controller = new ExtractTextController(client);

        ExtractTextResponse response = controller.extractText(request()).getData();

        assertThat(response.getItems()).isEmpty();
    }

    @Test
    void blankTextIsRejected() {
        DeepSeekClient client = mock(DeepSeekClient.class);
        ExtractTextController controller = new ExtractTextController(client);
        ExtractTextRequest request = request();
        request.setText("  ");

        assertThatThrownBy(() -> controller.extractText(request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("原文为空");
    }

    @Test
    void tokenBudgetGrowsWithFieldCount() {
        assertThat(ExtractTextController.maxTokensFor(1)).isEqualTo(3200);
        assertThat(ExtractTextController.maxTokensFor(7)).isEqualTo(4400);
        assertThat(ExtractTextController.maxTokensFor(50)).isEqualTo(6000);
    }
}
