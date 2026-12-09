package com.example.oa.business.semantic.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 语义层的可查询实体：一张物理表或视图 + 一份列白名单。
 * <p>
 * {@code searchableColumns} 是过滤器与返回列的唯一来源，执行器只认它，
 * 所以"能不能查这一列"是数据问题，不是代码问题。
 */
@TableName("semantic_entity")
@Data
public class SemanticEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String entityKey;
    private String tableName;
    private String pkColumn;
    private String labelZh;
    private String description;
    private String searchableColumns;
    private Integer enabled;
    private LocalDateTime updatedAt;
}
