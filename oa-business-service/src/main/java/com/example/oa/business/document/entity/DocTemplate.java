package com.example.oa.business.document.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 文档模板。
 * <p>
 * {@code fieldMap} 是"模板占位符 → 字段键"的 JSON 映射，它才是运行时字段名录的权威来源。
 */
@TableName("doc_template")
@Data
public class DocTemplate {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String code;
    private String name;
    private String docType;
    private Long docxFileId;
    /** JSON: {"contractNo":"contractNo", "${合同编号}":"contractNo"} 之类，按占位符原文映射 */
    private String fieldMap;
    private Integer status;
    private String createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
