package com.example.oa.system.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@TableName("sys_user_role")
@Data
public class SysUserRole {
    @TableId(type = IdType.ASSIGN_UUID)
    private String id;
    private String userId;
    private String roleId;
}
