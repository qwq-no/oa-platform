package com.example.oa.business.kb.vo;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 知识库管理列表的一行（B88）。
 * <p>
 * 只放管理页要展示的列：正文、块 id 这些不进列表，翻页也没人看。
 * {@code deptScope}/{@code roleScope} 为空 = 全员（口径见 {@code kb_doc} 注释），
 * 「空」的展示由前端翻译成群员都能看，后端不塞「全员」两字（那是展示层的事）。
 */
@Data
public class KbDocVO {

    private Long id;
    private String docKey;
    private String title;
    private String category;
    private Integer chunkCount;
    private String version;
    private String deptScope;
    private String roleScope;
    private LocalDate effectiveDate;
    private LocalDateTime updatedAt;
}
