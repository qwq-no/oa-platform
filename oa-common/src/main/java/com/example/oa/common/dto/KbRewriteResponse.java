package com.example.oa.common.dto;

import lombok.Data;

/**
 * 查询改写结果（B52）。{@code question} 是改写后的独立问题（≤80 字），
 * 失败时 ai-service 不抛错，而是回空串，由 business 决定退回原问题。
 */
@Data
public class KbRewriteResponse {

    private String question;
    private int promptTokens;
    private int completionTokens;
}
