package com.example.oa.system.pojo.dto;

import lombok.Data;

@Data
public class EmployeePageDTO {
    private Integer page = 1;
    private Integer pageSize = 10;
    private String keyword;
    private String departmentId;
    private Integer status;
    /** B117：按角色筛选（sys_user_role.role_id） */
    private String roleId;
    /** B117：与当前登录员工的汇报关系：all / superior / subordinate */
    private String relation;
}
