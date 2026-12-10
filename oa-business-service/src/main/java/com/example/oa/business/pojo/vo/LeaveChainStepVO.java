package com.example.oa.business.pojo.vo;

import lombok.Data;

/**
 * 请假审批链的一级（B60，给前端 67 直接渲染审批轨迹）。
 * <p>
 * 与 {@code leave_approval_step} 一一对应，多带了翻译好的 {@code decidedByName}
 * （前端不需要再查人）。
 */
@Data
public class LeaveChainStepVO {
    /** 审批级序，1 起 */
    private Integer level;
    /** 「部门负责人」「上级部门负责人」「人事总监」「总经理」 */
    private String label;
    /** waiting=未到 / pending=当前级 / approved / rejected / cancelled */
    private String decision;
    /** 实际审批人姓名（未处理为 null） */
    private String decidedByName;
    private String decidedAt;
    private String comment;
}
