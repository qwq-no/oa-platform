package com.example.oa.system.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@TableName("sys_menu")
@Data
public class SysMenu {
    @TableId(type = IdType.ASSIGN_UUID)
    private String id;
    private String parentId;
    private String name;
    private String type;
    private String path;
    private String component;
    private String icon;
    private String permission;
    private Integer sortOrder;
    private Integer status;
    private Integer visible;
    private String createdAt;
    private String updatedAt;
}
