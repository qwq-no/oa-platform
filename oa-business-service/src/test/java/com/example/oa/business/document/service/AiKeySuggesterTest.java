package com.example.oa.business.document.service;

import com.example.oa.business.feign.DocumentAiClient;
import com.example.oa.common.dto.SuggestKeysRequest;
import com.example.oa.common.dto.SuggestKeysResponse;
import com.example.oa.common.result.Result;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 英文键建议的成本控制（B23）：同标签只问一次模型；调用失败不写缓存，留重试机会。
 */
class AiKeySuggesterTest {

    private static Result<SuggestKeysResponse> reply(String label, String key) {
        SuggestKeysResponse.Suggestion s = new SuggestKeysResponse.Suggestion();
        s.setLabel(label);
        s.setKeyEn(key);
        s.setLabelZh(label);
        s.setConfidence(90);
        SuggestKeysResponse response = new SuggestKeysResponse();
        response.getSuggestions().add(s);
        return Result.success(response);
    }

    @Test
    void 同标签第二次不再调模型() {
        DocumentAiClient client = mock(DocumentAiClient.class);
        when(client.suggestKeys(any())).thenReturn(reply("班级", "className"));
        AiKeySuggester suggester = new AiKeySuggester(client);

        Map<String, String> first = suggester.suggest(List.of("班级"));
        Map<String, String> second = suggester.suggest(List.of("班级"));

        assertThat(first).containsEntry("班级", "className");
        assertThat(second).containsEntry("班级", "className");
        // 第二次直接走缓存，不再发请求
        verify(client, times(1)).suggestKeys(any());
    }

    @Test
    void 调用失败不写缓存以便重试() {
        DocumentAiClient client = mock(DocumentAiClient.class);
        when(client.suggestKeys(any())).thenThrow(new IllegalStateException("ai-service 不可用"));
        AiKeySuggester suggester = new AiKeySuggester(client);

        assertThat(suggester.suggest(List.of("班级"))).isEmpty();
        assertThat(suggester.suggest(List.of("班级"))).isEmpty();

        // 失败没有缓存，第二次仍然会尝试
        ArgumentCaptor<SuggestKeysRequest> captor = ArgumentCaptor.forClass(SuggestKeysRequest.class);
        verify(client, times(2)).suggestKeys(captor.capture());
        assertThat(captor.getAllValues().get(0).getLabels()).containsExactly("班级");
    }
}
