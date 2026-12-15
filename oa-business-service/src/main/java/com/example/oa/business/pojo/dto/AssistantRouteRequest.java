package com.example.oa.business.pojo.dto;

import lombok.Data;

/** B105：AI 对话入口路由入参（{@code POST /ai/act/assistant/route}）。 */
@Data
public class AssistantRouteRequest {
    /** 用户原话（≤500 字）。 */
    private String text;
}
