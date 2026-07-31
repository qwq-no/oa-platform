package com.example.oa.system.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.util.List;

@TableName("sys_role")
@Data
public class SysRole {
    @TableId(type = IdType.ASSIGN_UUID)
    private String id;
    private String code;
    private String name;
    private String description;
    /** 数据范围: 1=仅个人, 2=管辖内, 3=整个公司 */
    private Integer scope;
    private Integer status;
    private String deletedAt;
    private String createdAt;
    private String updatedAt;

    /** 关联的菜单 ID 列表（非数据库字段，仅用于 getById 回显） */
    @TableField(exist = false)
    private List<String> menuIds;

    /** 关联用户数（非数据库字段，仅用于列表展示） */
    @TableField(exist = false)
    private Integer userCount;
}
