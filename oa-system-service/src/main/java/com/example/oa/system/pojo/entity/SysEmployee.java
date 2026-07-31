package com.example.oa.system.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@TableName("sys_employee")
@Data
public class SysEmployee {
    @TableId(type = IdType.ASSIGN_UUID)
    private String id;
    private String userId;
    private String departmentId;
    private String employeeNo;
    private String realName;
    private Integer gender;
    private String phone;
    private String email;
    private String hireDate;
    private String position;
    private Integer status;
    private String createdAt;
    private String updatedAt;
}
