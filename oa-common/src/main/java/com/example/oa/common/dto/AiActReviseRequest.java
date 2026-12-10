package com.example.oa.common.dto;

import lombok.Data;

import java.util.List;
import java.util.Map;

/** B72：对话式修订请求（原步骤 + 用户一句话 → patch 数组）。 */
@Data
public class AiActReviseRequest {
    /** 用户最初的目标原话（可空）。 */
    private String goal;
    /** 当前版本的步骤（含 stepNo / action / params / rationale）。 */
    private List<Map<String, Object>> steps;
    /** 用户这一句话。 */
    private String text;
}
