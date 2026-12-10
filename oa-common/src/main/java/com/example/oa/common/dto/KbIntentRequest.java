package com.example.oa.common.dto;

import lombok.Data;

/**
 * 意图判定的入参（B59）。
 * <p>
 * 只送问题本身：路由要判的是"这句话在问什么"，送历史/摘要只会让判定跟着上一轮跑偏。
 */
@Data
public class KbIntentRequest {

    /** 用户问题（服务端截断到 300 字） */
    private String question;
}
