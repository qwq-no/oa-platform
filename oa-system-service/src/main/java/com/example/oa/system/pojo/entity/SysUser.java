package com.example.oa.system.pojo.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.IdType;
import lombok.Data;

@TableName("sys_user")
@Data
public class SysUser {
    @TableId(type = IdType.ASSIGN_UUID)
    private String id;
    private String username;
    private String passwordHash;
    private Boolean isActive;
    private Integer failedLoginCount;
    private String lockoutUntil;
    private String passwordChangedAt;
    private String lastLoginAt;
    private String createdAt;
    private String updatedAt;
    private Integer userCode;
}
