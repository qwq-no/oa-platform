package com.example.oa.common.dto;

import lombok.Data;

/**
 * B105：ai-service 的意图路由结果；B121 增加员工数据查询（query）。
 * <p>
 * {@code kind} 只有 {@code act}（办事）、{@code ask}（提问）与 {@code query}（查员工数据）；
 * 模型判不出、调用失败或未配置 Key 一律降级成 {@code ask}，不能让问答链路挂掉。
 */
@Data
public class AiActRouteResponse {
    /** act | ask | query */
    private String kind;
    private boolean degraded;
    private String reason;
}
