package com.example.oa.system.pojo.dto;

import lombok.Data;

import java.util.List;

@Data
public class EmployeeSaveDTO {
    private String departmentId;
    private String employeeNo;
    private String realName;
    private Integer gender;
    private String phone;
    private String email;
    private String position;
    private List<String> roleIds;
    private String superiorId;   // 直属上级员工ID，可选
}
