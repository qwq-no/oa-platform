package com.example.oa.system.pojo.dto;

import lombok.Data;

@Data
public class EmployeePageDTO {
    private Integer page = 1;
    private Integer pageSize = 10;
    private String keyword;
    private String departmentId;
    private Integer status;
}
