package com.example.oa.common.dto;

import lombok.Data;

import java.util.Map;

/**
 * B72：ai-service 的动作解析结果。
 * <p>
 * {@code clarify} 非空表示「判不出/缺参数」，调用方必须把它当失败处理——
 * 绝不猜参数（plans/71 §六）。
 */
@Data
public class AiActParseResponse {
    private String actionType;
    private Map<String, Object> params;
    private String clarify;
    private boolean degraded;
    private String reason;
    /** 证据：finish_reason 与正文长度（排查"开思考把 token 吃光"用）。 */
    private String finishReason;
    private int contentLength;
}
