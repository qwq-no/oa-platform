package com.example.oa.business.pojo.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 考勤补卡申请单（attendance_makeup，B62）。状态迁移必须过
 * {@link com.example.oa.business.support.AttendanceMakeupStateMachine}。
 */
@TableName("attendance_makeup")
@Data
public class AttendanceMakeup {
    @TableId
    private String id;
    private String employeeId;
    private String departmentId;
    private String checkDate;
    private String checkType;
    private String reason;
    private String status;
    private String approverId;
    private String approveTime;
    private String approveComment;
    private String source;
    private String createdAt;
    private String updatedAt;
}
