package com.example.oa.system.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@TableName("sys_role_menu")
@Data
public class SysRoleMenu {
    @TableId(type = IdType.ASSIGN_UUID)
    private String id;
    private String roleId;
    private String menuId;
}
