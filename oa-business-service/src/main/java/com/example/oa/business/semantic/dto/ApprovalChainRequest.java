package com.example.oa.business.semantic.dto;

import lombok.Data;

/**
 * 审批链解析入参（B59）。
 * <p>
 * 只描述"谁、请多久"，不描述"走哪个流程"——流程是规则算出来的，
 * 入参里出现流程名就等于把规则绕过去了。
 */
@Data
public class ApprovalChainRequest {

    /** 申请人工号（如 {@code EMP9006}）；也可传员工 id，两者都能定位 */
    private String employeeNo;
    /** 假期类型（如 ANNUAL），只参与解释文案，不参与规则求值 */
    private String leaveType;
    /** 请假天数（必填） */
    private Integer days;
    /** 开始日期 yyyy-MM-dd */
    private String startDate;
}
