package com.example.oa.business.document.service;

import com.example.oa.business.document.entity.DocFieldDict;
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
 * 字段键建议的成本控制（B23 / B36）：同标签同字典只问一次模型；调用失败不写缓存，留重试机会。
 * <p>
 * B36 新增两条：模板已有键要送下去（减少键名漂移）；缓存键带字典版本，字典一改就失效。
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

    private static DocFieldDict dictRow(String key, String label) {
        DocFieldDict row = new DocFieldDict();
        row.setFieldKey(key);
        row.setLabel(label);
        return row;
    }

    private static DocFieldDictService emptyDict() {
        DocFieldDictService dictService = mock(DocFieldDictService.class);
        when(dictService.list(any(), any())).thenReturn(List.of());
        return dictService;
    }

    @Test
    void 同标签第二次不再调模型() {
        DocumentAiClient client = mock(DocumentAiClient.class);
        when(client.suggestKeys(any())).thenReturn(reply("班级", "className"));
        AiKeySuggester suggester = new AiKeySuggester(client, emptyDict());

        Map<String, String> first = suggester.suggest(1L, List.of("班级"));
        Map<String, String> second = suggester.suggest(1L, List.of("班级"));

        assertThat(first).containsEntry("班级", "className");
        assertThat(second).containsEntry("班级", "className");
        // 第二次直接走缓存，不再发请求
        verify(client, times(1)).suggestKeys(any());
    }

    @Test
    void 调用失败不写缓存以便重试() {
        DocumentAiClient client = mock(DocumentAiClient.class);
        when(client.suggestKeys(any())).thenThrow(new IllegalStateException("ai-service 不可用"));
        AiKeySuggester suggester = new AiKeySuggester(client, emptyDict());

        assertThat(suggester.suggest(1L, List.of("班级"))).isEmpty();
        assertThat(suggester.suggest(1L, List.of("班级"))).isEmpty();

        // 失败没有缓存，第二次仍然会尝试
        ArgumentCaptor<SuggestKeysRequest> captor = ArgumentCaptor.forClass(SuggestKeysRequest.class);
        verify(client, times(2)).suggestKeys(captor.capture());
        assertThat(captor.getAllValues().get(0).getLabels()).containsExactly("班级");
    }

    @Test
    void 每批最多送六个标签() {
        DocumentAiClient client = mock(DocumentAiClient.class);
        when(client.suggestKeys(any())).thenReturn(Result.success(new SuggestKeysResponse()));
        AiKeySuggester suggester = new AiKeySuggester(client, emptyDict());

        // 8 个标签 → 6 + 2 两批（返工前是 50/批，输出会被截断）
        suggester.suggest(1L, List.of("l1", "l2", "l3", "l4", "l5", "l6", "l7", "l8"));

        ArgumentCaptor<SuggestKeysRequest> captor = ArgumentCaptor.forClass(SuggestKeysRequest.class);
        verify(client, times(2)).suggestKeys(captor.capture());
        assertThat(captor.getAllValues().get(0).getLabels()).hasSize(6);
        assertThat(captor.getAllValues().get(1).getLabels()).hasSize(2);
        assertThat(AiKeySuggester.BATCH_SIZE).isEqualTo(6);
    }

    /** B36 任务 7：模板字典里的已有键要随请求送下去（上限 200） */
    @Test
    void 已有键随请求下传() {
        DocumentAiClient client = mock(DocumentAiClient.class);
        when(client.suggestKeys(any())).thenReturn(reply("班级", "className"));
        DocFieldDictService dictService = mock(DocFieldDictService.class);
        when(dictService.list(any(), any())).thenReturn(List.of(
                dictRow("contractNo", "合同号"), dictRow("vessel", "船名"), dictRow("vessel", "船名")));
        AiKeySuggester suggester = new AiKeySuggester(client, dictService);

        suggester.suggest(7L, List.of("班级"));

        ArgumentCaptor<SuggestKeysRequest> captor = ArgumentCaptor.forClass(SuggestKeysRequest.class);
        verify(client).suggestKeys(captor.capture());
        // existingKeys 去重后按字典顺序
        assertThat(captor.getValue().getExistingKeys()).containsExactly("contractNo", "vessel");
        assertThat(captor.getValue().getLabels()).containsExactly("班级");
    }

    /** B36 任务 8：缓存键带字典版本——字典改了，同名标签要重新问 */
    @Test
    void 字典变化后缓存失效() {
        DocumentAiClient client = mock(DocumentAiClient.class);
        when(client.suggestKeys(any())).thenReturn(reply("班级", "className"));
        DocFieldDictService dictService = mock(DocFieldDictService.class);
        when(dictService.list(any(), any()))
                .thenReturn(List.of(dictRow("contractNo", "合同号")))
                .thenReturn(List.of(dictRow("contractNo", "合同号"), dictRow("vessel", "船名")));
        AiKeySuggester suggester = new AiKeySuggester(client, dictService);

        suggester.suggest(7L, List.of("班级"));
        suggester.suggest(7L, List.of("班级"));

        verify(client, times(2)).suggestKeys(any());
    }

    /** 模型明确说"没有建议"时写负缓存：同一字典下第二次不再花钱 */
    @Test
    void 没有建议也缓存() {
        DocumentAiClient client = mock(DocumentAiClient.class);
        when(client.suggestKeys(any())).thenReturn(Result.success(new SuggestKeysResponse()));
        AiKeySuggester suggester = new AiKeySuggester(client, emptyDict());

        assertThat(suggester.suggest(1L, List.of("备注"))).isEmpty();
        assertThat(suggester.suggest(1L, List.of("备注"))).isEmpty();

        verify(client, times(1)).suggestKeys(any());
        assertThat(AiKeySuggester.NEGATIVE_TTL_MS).isEqualTo(24L * 60 * 60 * 1000);
    }

    /** 无模板上下文（templateId 为空）也能工作，不查字典 */
    @Test
    void 无模板时按空字典处理() {
        DocumentAiClient client = mock(DocumentAiClient.class);
        when(client.suggestKeys(any())).thenReturn(reply("备注", "remark"));
        DocFieldDictService dictService = mock(DocFieldDictService.class);
        AiKeySuggester suggester = new AiKeySuggester(client, dictService);

        assertThat(suggester.suggest(null, List.of("备注"))).containsEntry("备注", "remark");
        verify(dictService, times(0)).list(any(), any());
    }
}
