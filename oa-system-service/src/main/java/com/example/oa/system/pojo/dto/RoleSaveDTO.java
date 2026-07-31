package com.example.oa.system.pojo.dto;

import lombok.Data;

import java.util.List;

@Data
public class RoleSaveDTO {
    private String code;
    private String name;
    private String description;
    /** 关联的菜单 ID 列表 */
    private List<String> menuIds;
    /** 数据范围: 1=仅个人, 2=管辖内, 3=整个公司 */
    private Integer scope;
}
