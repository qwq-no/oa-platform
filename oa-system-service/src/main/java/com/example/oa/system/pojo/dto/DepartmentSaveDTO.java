package com.example.oa.system.pojo.dto;

import lombok.Data;

/**
 * 部门新增/编辑请求体。
 */
@Data
public class DepartmentSaveDTO {
    private String name;
    private String parentId;
    private Integer sortOrder;
    private String managerId;
}
