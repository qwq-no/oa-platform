package com.example.oa.business.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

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
}
