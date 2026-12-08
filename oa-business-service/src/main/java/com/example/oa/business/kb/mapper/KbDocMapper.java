package com.example.oa.business.kb.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.oa.business.kb.entity.KbDoc;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface KbDocMapper extends BaseMapper<KbDoc> {

    /** 重导入用：按 doc_key 找在册那篇（含已软删的，软删的要复活而不是新插一条）。 */
    @Select("SELECT * FROM kb_doc WHERE doc_key = #{docKey} LIMIT 1")
    KbDoc selectByDocKey(@Param("docKey") String docKey);

    @Update("UPDATE kb_doc SET chunk_count = #{count}, updated_at = NOW() WHERE id = #{docId}")
    int updateChunkCount(@Param("docId") Long docId, @Param("count") int count);

    /** 重建索引时取 id → 标题的映射（只读 id/title，不搬全行）。 */
    @Select("SELECT id, title FROM kb_doc WHERE deleted = 0")
    List<KbDoc> selectAllAlive();
}
