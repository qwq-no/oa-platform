package com.example.oa.common.dto;

import lombok.Data;

/**
 * B121：ai-service 的员工查询计划入参。
 * <p>
 * 只把用户原话和已经算好的数据范围文案交给模型；模型不接收登录态，也不查库。
 */
@Data
public class AiActQueryPlanRequest {
    private String text;
    private String scopeLabel;
    private String deptName;
}
