package com.example.oa.business.document.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 电子印章素材（透明底 PNG）。 */
@TableName("doc_seal")
@Data
public class DocSeal {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String name;
    private Long deptId;
    /** 相对存储根目录的路径 */
    private String imagePath;
    private String ownerId;
    private Integer active;
    private LocalDateTime createdAt;
}
