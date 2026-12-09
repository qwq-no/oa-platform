package com.example.oa.business.semantic.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.oa.business.semantic.entity.SemanticEntity;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface SemanticEntityMapper extends BaseMapper<SemanticEntity> {

    /** 种子幂等导入：同一 entity_key 覆盖定义，不新增行。 */
    @Insert("INSERT INTO semantic_entity "
            + "(entity_key, table_name, pk_column, label_zh, description, searchable_columns, enabled) "
            + "VALUES (#{entityKey}, #{tableName}, #{pkColumn}, #{labelZh}, #{description}, #{searchableColumns}, #{enabled}) "
            + "ON DUPLICATE KEY UPDATE table_name = VALUES(table_name), pk_column = VALUES(pk_column), "
            + "label_zh = VALUES(label_zh), description = VALUES(description), "
            + "searchable_columns = VALUES(searchable_columns), enabled = VALUES(enabled)")
    int upsert(@Param("entityKey") String entityKey,
               @Param("tableName") String tableName,
               @Param("pkColumn") String pkColumn,
               @Param("labelZh") String labelZh,
               @Param("description") String description,
               @Param("searchableColumns") String searchableColumns,
               @Param("enabled") int enabled);
}
