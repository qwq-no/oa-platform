package com.example.oa.system.pojo.dto;

import lombok.Data;

@Data
public class MenuSaveDTO {
    private String parentId;
    private String name;
    private String type;
    private String path;
    private String component;
    private String icon;
    private String permission;
    private Integer sortOrder;
    private Integer visible;
}
