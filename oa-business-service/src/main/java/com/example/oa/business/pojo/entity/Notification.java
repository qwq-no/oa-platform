package com.example.oa.business.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@TableName("notification")
@Data
public class Notification {
    @TableId(type = IdType.ASSIGN_UUID)
    private String id;
    private String title;
    private String content;
    private String type;
    private String targetType;   // "all" | "specific"
    private String targetInfo;   // 目标描述
    private String publisherId;
    private String publishTime;
    private Integer status;
    private String createdAt;
    private String updatedAt;

    @TableField(exist = false)
    private Boolean isRead;

    @TableField(exist = false)
    private String publisherName;
}
