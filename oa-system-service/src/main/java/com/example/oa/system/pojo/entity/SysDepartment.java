package com.example.oa.system.pojo.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@TableName("sys_department")
@Data
public class SysDepartment {
    @TableId(type = IdType.ASSIGN_UUID)
    private String id;
    private String name;
    private String parentId;
    private Integer sortOrder;
    private String managerId;
    private Integer status;
    private String createdAt;
    private String updatedAt;
    private String deletedAt;
}
