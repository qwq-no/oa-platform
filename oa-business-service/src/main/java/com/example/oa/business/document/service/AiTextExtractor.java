package com.example.oa.business.document.service;

import com.example.oa.business.feign.DocumentAiClient;
import com.example.oa.common.dto.ExtractTextRequest;
import com.example.oa.common.dto.ExtractTextResponse;
import com.example.oa.common.result.Result;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 调 ai-service 做文本摘录（B34）。
 * <p>
 * 只做一件事：把字段列表与原文整篇送过去（不逐字段调用），拿回"从原文摘录到的值"。
 * 任何异常都降级成 {@code null}：规则层的结果必须照常返回，文本识别不能因为模型挂了就 500。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiTextExtractor {

    private final DocumentAiClient aiClient;

    /**
     * @return AI 摘录的条目；模型不可用/超时/解析失败返回 {@code null}（调用方保持规则结果）
     */
    public List<ExtractTextResponse.Item> extract(String text, List<ExtractTextRequest.Field> fields) {
        if (text == null || text.isBlank() || fields == null || fields.isEmpty()) {
            return null;
        }
        ExtractTextRequest request = new ExtractTextRequest();
        request.setText(text);
        request.setFields(new ArrayList<>(fields));
        try {
            Result<ExtractTextResponse> result = aiClient.extractText(request);
            if (result == null || result.getData() == null || result.getData().getItems() == null) {
                log.info("模型没有返回文本摘录结果，保持规则结果（{} 个字段）", fields.size());
                return null;
            }
            return result.getData().getItems();
        } catch (Exception e) {
            // 与 TemplateDetectService 的降级口径一致：模型不可用只 warn，业务照常
            log.warn("文本摘录调用失败，保持规则结果（{} 个字段）: {}", fields.size(), e.getMessage());
            return null;
        }
    }
}
