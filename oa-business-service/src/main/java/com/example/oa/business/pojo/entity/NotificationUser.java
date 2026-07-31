package com.example.oa.business.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@TableName("notification_user")
@Data
public class NotificationUser {
    @TableId(type = IdType.ASSIGN_UUID)
    private String id;
    private String notificationId;
    private String userId;
    private Integer isRead;
    private String readAt;
}
