package com.example.oa.business.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 请假逐级审批行（B60，迁移 34）。
 * <p>
 * 一单一级一行：{@code candidates_json} 是**提交时**的候选人快照，
 * 所以组织架构以后调整不会改写已在途的单子。
 */
@TableName("leave_approval_step")
@Data
public class LeaveApprovalStep {

    public static final String WAITING = "waiting";
    public static final String PENDING = "pending";
    public static final String APPROVED = "approved";
    public static final String REJECTED = "rejected";
    public static final String CANCELLED = "cancelled";

    @TableId(type = IdType.ASSIGN_UUID)
    private String id;
    private String leaveId;
    private Integer level;
    /** resolver 原文：dept_manager / parent_dept_manager / role:xxx / position:xxx */
    private String approverType;
    private String label;
    /** 快照：[{employeeId, employeeNo, realName, deptName}] */
    private String candidatesJson;
    private String decision;
    private String decidedBy;
    private String comment;
    private String decidedAt;
    private String createdAt;
    private String updatedAt;
}
