package com.example.oa.business.document.dto;

import lombok.Data;

/**
 * 文本识别请求（B34）：一段人写的文字 + 模板；标签表由模板的字典与绑定字段决定。
 */
@Data
public class ParseTextRequest {

    private Long templateId;

    private String text;
}
