package com.example.oa.common.dto;

import lombok.Data;

/**
 * 一轮问答（B52）：前端持有历史并回传，服务端不存会话。
 * <p>
 * {@code q} 是用户原问题，{@code a} 是上一轮答案正文（收口后的那段话）。
 * 两个字段都可能为空：{@code q} 为空的轮次在 business 侧会被丢弃，
 * {@code a} 为空（上一轮拒答）时历史里只保留问题。
 */
@Data
public class KbRound {

    private String q;
    private String a;
}
