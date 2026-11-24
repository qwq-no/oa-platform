package com.example.oa.business.document.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 字段字典与别名库。
 * <p>
 * 注意：运行时字段名录以模板占位符为准，本表只提供"字段键 → 中文标签 / 同义词 / 格式约束"。
 */
@TableName("doc_field_dict")
@Data
public class DocFieldDict {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String docType;
    private String fieldKey;
    private String label;
    /** JSON 数组，如 ["合同编号","合同号","单号"] */
    private String synonyms;
    private String valueType;
    private String formatRule;
    private String sample;
    private Integer required;
    private Integer sortNo;
    private LocalDateTime createdAt;
}
