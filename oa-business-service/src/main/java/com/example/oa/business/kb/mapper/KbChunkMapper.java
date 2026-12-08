package com.example.oa.business.kb.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.oa.business.kb.entity.KbChunk;
import com.example.oa.business.kb.entity.KbChunkBrief;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface KbChunkMapper extends BaseMapper<KbChunk> {

    /**
     * 启动时重建索引的来源：只取检索要用的四列（id / docId / 章节路径 / 原文）。
     * BM25 吃 content，引用与摘要吃 heading_path / doc_id，别把整行实体读出来。
     */
    @Select("SELECT id, doc_id AS docId, heading_path AS headingPath, content "
            + "FROM kb_chunk WHERE deleted = 0 ORDER BY id")
    List<KbChunkBrief> selectAllForIndex();

    @Select("SELECT * FROM kb_chunk WHERE doc_id = #{docId} AND deleted = 0 ORDER BY seq")
    List<KbChunk> selectByDocId(@Param("docId") Long docId);

    /** 重导入：先软删这篇的旧块，保证不残留。 */
    @Update("UPDATE kb_chunk SET deleted = 1 WHERE doc_id = #{docId} AND deleted = 0")
    int softDeleteByDocId(@Param("docId") Long docId);

    @Select("SELECT COUNT(*) FROM kb_chunk WHERE deleted = 0")
    long countAlive();
}
