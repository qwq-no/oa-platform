package com.example.oa.business.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@TableName("attendance_time_config")
@Data
public class AttendanceTimeConfig {
    @TableId(type = IdType.ASSIGN_UUID)
    private String id;
    private String label;
    private String type;
    private String startTime;
    private String endTime;
    private Integer sortOrder;
    private Integer status;
    private String deletedAt;
    private String createdAt;
    private String updatedAt;
}
