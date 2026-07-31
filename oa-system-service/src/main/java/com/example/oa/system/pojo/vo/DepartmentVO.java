package com.example.oa.system.pojo.vo;

import lombok.Data;
import java.util.List;

/**
 * 部门树节点。
 */
@Data
public class DepartmentVO {
    private String id;
    private String name;
    private String parentId;
    private Integer sortOrder;
    private String managerId;
    private String managerName;  // 联表查主管姓名
    private Integer status;
    private List<DepartmentVO> children;
}
