package com.example.oa.business.kb.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 一篇知识库语料。
 * <p>
 * {@code docKey} 是相对 {@code data/kb} 的路径去掉 {@code .md}（如 {@code 制度/差旅费管理办法}），
 * 唯一键，重导入靠它幂等。{@code chunkCount} 只是冗余计数，导入后回填，别拿它当检索依据。
 */
@TableName("kb_doc")
@Data
public class KbDoc {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String docKey;
    private String title;
    private String category;
    /** 可见范围；空 = 全员。本批只落字段，过滤留给 48。 */
    private String deptScope;
    private String roleScope;
    private LocalDate effectiveDate;
    private String version;
    private Integer chunkCount;
    private Integer deleted;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
