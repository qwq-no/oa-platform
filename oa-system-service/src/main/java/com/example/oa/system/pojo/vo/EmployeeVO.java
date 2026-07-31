package com.example.oa.system.pojo.vo;

import lombok.Data;

import java.util.List;

@Data
public class EmployeeVO {
    private String id;
    private String userId;
    private String departmentId;
    private String departmentName;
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

    /** 角色名称列表（非数据库字段，列表查询时填充） */
    private List<String> roleNames;

    /** 角色 ID 列表（非数据库字段，编辑回显用） */
    private List<String> roleIds;

    /** 直属上级员工ID */
    private String superiorId;

    /** 直属上级姓名 */
    private String superiorName;
}
