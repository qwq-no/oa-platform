package com.example.oa.business.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.example.oa.business.pojo.vo.LeaveChainStepVO;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.util.List;

@TableName("leave_request")
@Data
public class LeaveRequest {
    @TableId(type = IdType.ASSIGN_UUID)
    private String id;
    private String employeeId;
    private String departmentId;
    private String leaveType;
    private String startDate;
    private String endDate;
    private Double durationDays;
    private String reason;
    private String status;
    private String approverId;
    private String approveTime;
    private String approveComment;
    private String createdAt;
    private String updatedAt;

    /** B60：当前审批级（1 起）；历史单恒为 1 */
    private Integer currentLevel;
    /** B60：提交时快照的总级数；历史单恒为 1 */
    private Integer totalLevels;
    /** B60：提交时的审批链快照；NULL = 历史单（走旧逻辑）。库里是 JSON，API 不直接暴露（看 chain） */
    @JsonIgnore
    private String chainJson;

    /** 当前级的中文名（部门负责人 / 上级部门负责人 / 人事总监 / 总经理），非库字段 */
    @TableField(exist = false)
    private String currentLabel;
    /** 审批轨迹（各级 label + decision + 实际审批人），非库字段 */
    @TableField(exist = false)
    private List<LeaveChainStepVO> chain;

    // ---------------------------------------------------------------- B69 展示姓名（非库字段）

    /** 申请人姓名（{@code sys_employee.real_name}，按 {@code employee_id}）；查不到为 null */
    @TableField(exist = false)
    private String employeeName;
    /** 申请人部门名（{@code sys_department.name}，按 {@code department_id}）；部门为空/查不到为 null */
    @TableField(exist = false)
    private String departmentName;
    /** 审批人姓名（按 {@code approver_id}；老单＝实际审批人，多级单＝最后一级实际审批人）；未批为 null */
    @TableField(exist = false)
    private String approverName;
}
