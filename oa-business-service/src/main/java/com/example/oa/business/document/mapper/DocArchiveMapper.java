package com.example.oa.business.document.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.oa.business.document.entity.DocArchive;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface DocArchiveMapper extends BaseMapper<DocArchive> {

    /** 到期扫描的候选：已归档、有到期日、未提醒过、到期日在 limit 之内（含已过期）。 */
    @Select("SELECT * FROM doc_archive "
            + "WHERE status = 'archived' AND due_date IS NOT NULL AND notified_at IS NULL "
            + "AND due_date <= #{limit} ORDER BY due_date ASC, id ASC")
    List<DocArchive> selectDue(@Param("limit") LocalDate limit);

    @Update("UPDATE doc_archive SET notified_at = #{notifiedAt}, updated_at = #{notifiedAt} WHERE id = #{id}")
    int markNotified(@Param("id") Long id, @Param("notifiedAt") LocalDateTime notifiedAt);

    @Update("UPDATE doc_archive SET status = #{status}, remark = #{remark}, updated_at = #{updatedAt} WHERE id = #{id}")
    int updateStatus(@Param("id") Long id, @Param("status") String status,
                     @Param("remark") String remark, @Param("updatedAt") LocalDateTime updatedAt);

    @Select("SELECT category AS label, COUNT(*) AS count FROM doc_archive "
            + "WHERE status = 'archived' GROUP BY category ORDER BY category")
    List<Map<String, Object>> countByCategory();

    @Select("SELECT YEAR(created_at) AS label, COUNT(*) AS count FROM doc_archive "
            + "WHERE status = 'archived' GROUP BY YEAR(created_at) ORDER BY label DESC")
    List<Map<String, Object>> countByYear();

    @Select("SELECT COALESCE(template_code, 'UNKNOWN') AS code, "
            + "COALESCE(MAX(template_name), '未关联模板') AS name, COUNT(*) AS count "
            + "FROM doc_archive WHERE status = 'archived' GROUP BY COALESCE(template_code, 'UNKNOWN') "
            + "ORDER BY count DESC")
    List<Map<String, Object>> countByTemplate();
}
