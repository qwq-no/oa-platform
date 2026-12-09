package com.example.oa.business.semantic.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.oa.business.semantic.entity.SemanticRelation;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface SemanticRelationMapper extends BaseMapper<SemanticRelation> {

    @Insert("INSERT INTO semantic_relation "
            + "(relation_key, from_entity, to_entity, kind, from_col, to_col, sql_fragment, label_zh, description, enabled) "
            + "VALUES (#{relationKey}, #{fromEntity}, #{toEntity}, #{kind}, #{fromCol}, #{toCol}, #{sqlFragment}, #{labelZh}, #{description}, #{enabled}) "
            + "ON DUPLICATE KEY UPDATE from_entity = VALUES(from_entity), to_entity = VALUES(to_entity), "
            + "kind = VALUES(kind), from_col = VALUES(from_col), to_col = VALUES(to_col), "
            + "sql_fragment = VALUES(sql_fragment), label_zh = VALUES(label_zh), "
            + "description = VALUES(description), enabled = VALUES(enabled)")
    int upsert(@Param("relationKey") String relationKey,
               @Param("fromEntity") String fromEntity,
               @Param("toEntity") String toEntity,
               @Param("kind") String kind,
               @Param("fromCol") String fromCol,
               @Param("toCol") String toCol,
               @Param("sqlFragment") String sqlFragment,
               @Param("labelZh") String labelZh,
               @Param("description") String description,
               @Param("enabled") int enabled);
}
