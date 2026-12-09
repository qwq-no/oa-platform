package com.example.oa.business.semantic.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.oa.business.semantic.entity.SemanticRule;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;

@Mapper
public interface SemanticRuleMapper extends BaseMapper<SemanticRule> {

    @Insert("INSERT INTO semantic_rule "
            + "(rule_key, when_json, then_json, scope, label_zh, source, kind, priority, "
            + "effective_from, effective_to, supersedes, enabled) VALUES "
            + "(#{ruleKey}, #{whenJson}, #{thenJson}, #{scope}, #{labelZh}, #{source}, #{kind}, #{priority}, "
            + "#{effectiveFrom}, #{effectiveTo}, #{supersedes}, #{enabled}) "
            + "ON DUPLICATE KEY UPDATE when_json = VALUES(when_json), then_json = VALUES(then_json), "
            + "scope = VALUES(scope), label_zh = VALUES(label_zh), source = VALUES(source), "
            + "kind = VALUES(kind), priority = VALUES(priority), effective_from = VALUES(effective_from), "
            + "effective_to = VALUES(effective_to), supersedes = VALUES(supersedes), enabled = VALUES(enabled)")
    int upsert(@Param("ruleKey") String ruleKey,
               @Param("whenJson") String whenJson,
               @Param("thenJson") String thenJson,
               @Param("scope") String scope,
               @Param("labelZh") String labelZh,
               @Param("source") String source,
               @Param("kind") String kind,
               @Param("priority") int priority,
               @Param("effectiveFrom") LocalDate effectiveFrom,
               @Param("effectiveTo") LocalDate effectiveTo,
               @Param("supersedes") String supersedes,
               @Param("enabled") int enabled);
}
