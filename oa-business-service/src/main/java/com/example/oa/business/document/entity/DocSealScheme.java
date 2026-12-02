package com.example.oa.business.document.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 印章方案：一套"印章 + 位置"的组合，一个文档模板可以有多个 */
@Data
@TableName("doc_seal_scheme")
public class DocSealScheme {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long templateId;

    private String name;

    private Integer sortNo;

    private LocalDateTime createdAt;
}
