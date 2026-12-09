package com.example.oa.business.semantic.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 语义层的实体关系。
 * <p>
 * {@code sqlFragment} 只允许出现占位符（见 {@code SemanticSqlBuilder} 的白名单），
 * 执行器替换前会校验字符集，所以片段本身写不出任意 SQL。
 * <ul>
 *   <li>{@code fk}：片段是 {@code JOIN ... ON} 后面的谓词；</li>
 *   <li>{@code join_table}：片段是一条完整谓词（本批用 EXISTS 子查询，避免为中间表硬造别名）；</li>
 *   <li>{@code recursive}：片段是一次向上跳的谓词，由递归 CTE 逐级套用。</li>
 * </ul>
 */
@TableName("semantic_relation")
@Data
public class SemanticRelation {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String relationKey;
    private String fromEntity;
    private String toEntity;
    /** fk / join_table / recursive */
    private String kind;
    private String fromCol;
    private String toCol;
    private String sqlFragment;
    private String labelZh;
    private String description;
    private Integer enabled;
    private LocalDateTime updatedAt;
}
