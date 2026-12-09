package com.example.oa.business.semantic.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 结构化规则：条件（DSL）+ 结论。
 * <p>
 * 规则只加数据、不改代码；冲突语义见 {@code D-23}，由 {@code RuleEvaluator} 统一实现。
 */
@TableName("semantic_rule")
@Data
public class SemanticRule {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String ruleKey;
    /** JSON DSL：{"all":[{"field":..,"op":..,"value":..}]} */
    private String whenJson;
    /** JSON 结论：{"require":[...],"conclusion":"...","reason":"..."} */
    private String thenJson;
    /** system / policy */
    private String scope;
    private String labelZh;
    private String source;
    /** requirement / exception / constraint */
    private String kind;
    private Integer priority;
    private LocalDate effectiveFrom;
    private LocalDate effectiveTo;
    /** JSON 数组：显式覆盖的 rule_key */
    private String supersedes;
    private Integer enabled;
    private LocalDateTime updatedAt;
}
