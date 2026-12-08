package com.example.oa.common.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 查询改写请求（B52）：把"那要谁批"这类依赖上文的追问，改写成能独立检索的一句话。
 * <p>
 * {@code rounds} 只带最近 2 轮（business 侧已截断），{@code summary} 可选。
 */
@Data
public class KbRewriteRequest {

    /** 早前对话摘要，可为空 */
    private String summary;
    /** 最近 2 轮原文，按时间正序（最后一条最旧） */
    private List<KbRound> rounds = new ArrayList<>();
    /** 当前问题（原样） */
    private String question;
}
