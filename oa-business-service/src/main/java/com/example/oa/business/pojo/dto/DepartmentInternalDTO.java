package com.example.oa.business.pojo.dto;

import lombok.Data;
import java.util.List;

/**
 * 从 system-service 的 DepartmentVO JSON 反序列化。
 */
@Data
public class DepartmentInternalDTO {
    private String id;
    private String name;
    private String parentId;
    private String managerId;
    private String managerName;
    private Integer status;
    private List<DepartmentInternalDTO> children;
}
