package com.example.oa.system.pojo.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.IdType;
import lombok.Data;

@TableName("sys_refresh_token")
@Data
public class SysRefreshToken {
    @TableId(type = IdType.ASSIGN_UUID)
    private String id;
    private String userId;
    private String tokenHash;
    private String issuedAt;
    private String expiresAt;
    private Boolean revoked;
    private String revokedAt;
    private String replacedBy;
    private String deviceInfo;
    private String ip;
    private String lastUsedAt;
    private String createdAt;
    private String updatedAt;
}
