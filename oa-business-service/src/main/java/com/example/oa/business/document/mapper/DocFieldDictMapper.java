package com.example.oa.business.document.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.oa.business.document.entity.DocFieldDict;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface DocFieldDictMapper extends BaseMapper<DocFieldDict> {

    /**
     * 某个模板自己的字典（B25：字典属于模板，不再按 doc_type 全局一套）。
     */
    @Select("SELECT * FROM doc_field_dict WHERE template_id = #{templateId} ORDER BY sort_no, id")
    List<DocFieldDict> selectByTemplateId(@Param("templateId") Long templateId);

    /**
     * 种子行：{@code template_id IS NULL}，按 doc_type 归堆，供新建模板复制。
     * <p>
     * 唯一键是 {@code (template_id, field_key)}，NULL 不参与唯一性，
     * 所以不同 doc_type 的同名字段可以各留一条种子。
     */
    @Select("SELECT * FROM doc_field_dict WHERE template_id IS NULL AND doc_type = #{docType} ORDER BY sort_no, id")
    List<DocFieldDict> selectSeedsByDocType(@Param("docType") String docType);

    /**
     * 本模板以外的字典行（B27：跨字典复用的读来源）。
     * <p>
     * 含种子行（{@code template_id IS NULL}）与所有其他模板的行。只读：
     * 复用的键不会写回本模板（D-14 写仍按模板隔离）。排序只为让结果稳定可读，
     * 平手判定由 {@code TemplateDetectService} 显式比较 {@code id}，不依赖这里的顺序。
     */
    @Select("SELECT * FROM doc_field_dict WHERE template_id IS NULL OR template_id <> #{templateId} "
            + "ORDER BY id")
    List<DocFieldDict> selectOutsideTemplate(@Param("templateId") Long templateId);

    @Select("SELECT * FROM doc_field_dict WHERE template_id = #{templateId} AND field_key = #{fieldKey} LIMIT 1")
    DocFieldDict selectByTemplateAndKey(@Param("templateId") Long templateId,
                                        @Param("fieldKey") String fieldKey);

    @Select("SELECT * FROM doc_field_dict WHERE template_id IS NULL AND doc_type = #{docType} "
            + "AND field_key = #{fieldKey} LIMIT 1")
    DocFieldDict selectSeedByDocTypeAndKey(@Param("docType") String docType,
                                           @Param("fieldKey") String fieldKey);
}
