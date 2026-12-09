package com.example.oa.business.document.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 档案号取号器（B63）。按「类别 + 年份」独立流水，{@code FOR UPDATE} 行锁保证并发不撞号。
 * <p>
 * 绝不用 {@code MAX(archive_no)+1}：并发时两个事务会读到同一个 MAX。
 * 业务侧由 {@code ArchiveRegistrar} 包在一个短事务里，拿号与插档案同一事务。
 */
@Mapper
public interface DocArchiveSeqMapper {

    @Select("SELECT next_no FROM doc_archive_seq WHERE category = #{category} AND year = #{year} FOR UPDATE")
    Integer selectForUpdate(@Param("category") String category, @Param("year") int year);

    @Insert("INSERT INTO doc_archive_seq (category, year, next_no) VALUES (#{category}, #{year}, #{nextNo})")
    int insertRow(@Param("category") String category, @Param("year") int year, @Param("nextNo") int nextNo);

    @Update("UPDATE doc_archive_seq SET next_no = #{nextNo} WHERE category = #{category} AND year = #{year}")
    int updateNext(@Param("category") String category, @Param("year") int year, @Param("nextNo") int nextNo);
}
