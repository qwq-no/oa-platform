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

    /**
     * 所属模板；{@code null} = 种子行（供新建模板复制，不参与任何模板的匹配）。
     * <p>
     * B25 起字典按模板隔离：别名有语境，同一个词在不同文件里近义词不同。
     * 唯一键为 {@code (template_id, field_key)}。
     */
    private Long templateId;

    /** 单据类型：保留作历史/种子归类，不再参与匹配（匹配只看 templateId）。 */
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
