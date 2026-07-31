package com.example.oa.business.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@TableName("attendance_record")
@Data
public class AttendanceRecord {
    @TableId(type = IdType.ASSIGN_UUID)
    private String id;
    private String employeeId;
    private String timeConfigId;
    private String checkInDate;
    private String checkInTime;
    private String checkInType;
    private String checkInIp;
    private String checkInLocation;
    private String remark;
    private String createdAt;

    /** 时间段标签（非数据库字段，列表展示用） */
    @TableField(exist = false)
    private String timeConfigLabel;
}
