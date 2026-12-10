package com.example.oa.business.pojo.dto;

import lombok.Data;

import java.util.Map;

/**
 * B72：生成方案（{@code POST /ai/act/plan}）。
 * <p>
 * 两种入参二选一：直接给 {@code actionType + params}，或给一句 {@code goal} 让 ai-service 解析。
 */
@Data
public class ActPlanRequest {
    /** 用户原话（≤500）；与 actionType 二选一。 */
    private String goal;
    private String actionType;
    private Map<String, Object> params;
}
