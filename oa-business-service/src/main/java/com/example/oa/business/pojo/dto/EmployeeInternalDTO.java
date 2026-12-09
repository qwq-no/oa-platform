package com.example.oa.business.pojo.dto;

import lombok.Data;

/**
 * 从 system-service 的 EmployeeVO JSON 反序列化。
 */
@Data
public class EmployeeInternalDTO {
    private String id;
    private String userId;
    private String departmentId;
    private String departmentName;
    private String employeeNo;
    private String realName;
    private String phone;
    private String email;
    private Integer status;
    /** 入职日期（yyyy-MM-dd），B61 起用于按工龄算年假额度。 */
    private String hireDate;
}
