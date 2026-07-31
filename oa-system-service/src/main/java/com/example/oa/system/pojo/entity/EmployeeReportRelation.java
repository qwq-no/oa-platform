package com.example.oa.system.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@TableName("employee_report_relation")
@Data
public class EmployeeReportRelation {
    @TableId(type = IdType.ASSIGN_UUID)
    private String id;
    private String superiorId;
    private String subordinateId;
    private String createdAt;
}
