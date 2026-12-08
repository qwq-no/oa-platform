package com.example.oa.common.dto;

import lombok.Data;

/**
 * 摘要压缩结果（B52）。{@code summary} ≤120 字；失败时回空串，business 保留旧摘要。
 */
@Data
public class KbSummarizeResponse {

    private String summary;
    private int promptTokens;
    private int completionTokens;
}
