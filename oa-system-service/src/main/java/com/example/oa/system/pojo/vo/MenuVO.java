package com.example.oa.system.pojo.vo;

import lombok.Data;
import java.util.List;

/**
 * 菜单树节点 — 前端动态渲染侧边栏。
 */
@Data
public class MenuVO {
    private String id;
    private String parentId;
    private String name;
    private String type;
    private String path;
    private String component;
    private String icon;
    private Integer sortOrder;
    private List<MenuVO> children;
}
