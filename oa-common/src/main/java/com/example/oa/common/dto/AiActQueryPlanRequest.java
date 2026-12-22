package com.example.oa.common.dto;

import lombok.Data;

/**
 * B121/B124：ai-service 的数据查询计划入参。
 * <p>
 * 只把用户原话、已经算好的数据范围文案、部门名与今天日期交给模型；模型不接收登录态，也不查库。
 */
@Data
public class AiActQueryPlanRequest {
    private String text;
    private String scopeLabel;
    private String deptName;
    /** 服务器当天日期（ISO YYYY-MM-DD），供模型换算“本月/本周/今天”。 */
    private String today;
}
