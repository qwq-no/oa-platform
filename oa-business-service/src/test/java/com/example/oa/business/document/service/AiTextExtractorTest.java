package com.example.oa.business.document.service;

import com.example.oa.business.feign.DocumentAiClient;
import com.example.oa.common.dto.ExtractTextRequest;
import com.example.oa.common.dto.ExtractTextResponse;
import com.example.oa.common.result.Result;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * B36：文本摘录的三个省钱口径。
 * <ol>
 *   <li>规则层全中 → 不调用模型；</li>
 *   <li>命中字段带 {@code currentValue}（已定值）送出；</li>
 *   <li>超 6000 字按行分段、逐段调用、同键取高置信度，不静默截断。</li>
 * </ol>
 */
class AiTextExtractorTest {

    private static ExtractTextRequest.Field field(String key, String label) {
        ExtractTextRequest.Field field = new ExtractTextRequest.Field();
        field.setKey(key);
        field.setLabel(label);
        return field;
    }

    private static ExtractTextResponse item(String key, String value, int confidence) {
        ExtractTextResponse.Item item = new ExtractTextResponse.Item();
        item.setKey(key);
        item.setValue(value);
        item.setConfidence(confidence);
        ExtractTextResponse response = new ExtractTextResponse();
        response.getItems().add(item);
        return response;
    }

    @Test
    void 规则层全中时不调用模型() {
        DocumentAiClient client = mock(DocumentAiClient.class);
        AiTextExtractor extractor = new AiTextExtractor(client);

        List<ExtractTextResponse.Item> items = extractor.extract(
                "姓名：小明", List.of(field("name", "姓名")), Map.of("name", "小明"));

        assertThat(items).isNull();
        verify(client, never()).extractText(any());
    }

    @Test
    void 命中字段带已定值送出_未命中字段不带() {
        DocumentAiClient client = mock(DocumentAiClient.class);
        when(client.extractText(any())).thenReturn(Result.success(item("mobile", "13900000000", 90)));
        AiTextExtractor extractor = new AiTextExtractor(client);
        List<ExtractTextRequest.Field> fields = List.of(field("name", "姓名"), field("mobile", "手机号"));

        extractor.extract("姓名：小明\n联系方式 13900000000", fields, Map.of("name", "小明"));

        ArgumentCaptor<ExtractTextRequest> captor = ArgumentCaptor.forClass(ExtractTextRequest.class);
        verify(client).extractText(captor.capture());
        List<ExtractTextRequest.Field> sent = captor.getValue().getFields();
        assertThat(sent).hasSize(2);
        assertThat(sent.get(0).getCurrentValue()).isEqualTo("小明");
        assertThat(sent.get(1).getCurrentValue()).isNull();
    }

    @Test
    void 超长原文按行分段_同键取高置信度() {
        DocumentAiClient client = mock(DocumentAiClient.class);
        when(client.extractText(any()))
                .thenReturn(Result.success(item("name", "甲", 60)))
                .thenReturn(Result.success(item("name", "乙", 92)));
        AiTextExtractor extractor = new AiTextExtractor(client);

        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 400; i++) {
            text.append("第").append(i).append("行：这是一段用来凑长度的测试文本内容\n");
        }
        assertThat(text.length()).isGreaterThan(AiTextExtractor.MAX_SEGMENT_CHARS);

        List<ExtractTextResponse.Item> items = extractor.extract(
                text.toString(), List.of(field("name", "姓名")), Map.of());

        assertThat(items).hasSize(1);
        assertThat(items.get(0).getValue()).isEqualTo("乙");
        assertThat(items.get(0).getConfidence()).isEqualTo(92);
        verify(client, times(2)).extractText(any());
    }

    @Test
    void 某一段失败时保留已拿到的部分() {
        DocumentAiClient client = mock(DocumentAiClient.class);
        when(client.extractText(any()))
                .thenReturn(Result.success(item("name", "甲", 60)))
                .thenThrow(new IllegalStateException("ai-service 超时"));
        AiTextExtractor extractor = new AiTextExtractor(client);

        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 400; i++) {
            text.append("第").append(i).append("行：这是一段用来凑长度的测试文本内容\n");
        }

        List<ExtractTextResponse.Item> items = extractor.extract(
                text.toString(), List.of(field("name", "姓名")), Map.of());

        assertThat(items).hasSize(1);
        assertThat(items.get(0).getValue()).isEqualTo("甲");
    }

    @Test
    void 分段既不超长也不丢内容() {
        String shortText = "姓名：小明";
        assertThat(AiTextExtractor.split(shortText)).containsExactly(shortText);

        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 500; i++) {
            text.append("第").append(i).append("行：这是一段用来凑长度的测试文本内容\n");
        }
        List<String> segments = AiTextExtractor.split(text.toString());

        assertThat(segments).hasSizeGreaterThan(1);
        assertThat(segments).allMatch(s -> s.length() <= AiTextExtractor.MAX_SEGMENT_CHARS);
        assertThat(String.join("", segments)).isEqualTo(text.toString());
    }

    @Test
    void 单行超长时按字符切开而不是丢弃() {
        String text = "x".repeat(AiTextExtractor.MAX_SEGMENT_CHARS + 500);
        List<String> segments = AiTextExtractor.split(text);

        assertThat(segments).hasSize(2);
        assertThat(String.join("", segments)).isEqualTo(text);
        assertThat(segments).allMatch(s -> s.length() <= AiTextExtractor.MAX_SEGMENT_CHARS);
    }

    @Test
    void 模型没有返回条目时保持规则结果() {
        DocumentAiClient client = mock(DocumentAiClient.class);
        when(client.extractText(any())).thenReturn(Result.success(new ExtractTextResponse()));
        AiTextExtractor extractor = new AiTextExtractor(client);

        assertThat(extractor.extract("原文", List.of(field("name", "姓名")), Map.of())).isEmpty();
    }

    @Test
    void 字段为空时直接返回null() {
        DocumentAiClient client = mock(DocumentAiClient.class);
        AiTextExtractor extractor = new AiTextExtractor(client);

        assertThat(extractor.extract("原文", new ArrayList<>(), Map.of())).isNull();
        verify(client, never()).extractText(any());
    }
}
