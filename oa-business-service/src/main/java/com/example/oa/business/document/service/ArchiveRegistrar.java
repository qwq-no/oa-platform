package com.example.oa.business.document.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.example.oa.business.document.entity.DocArchive;
import com.example.oa.business.document.entity.DocFile;
import com.example.oa.business.document.entity.DocTemplate;
import com.example.oa.business.document.mapper.DocArchiveMapper;
import com.example.oa.business.document.mapper.DocArchiveSeqMapper;
import com.example.oa.business.document.mapper.DocFileMapper;
import com.example.oa.business.document.mapper.DocTemplateMapper;
import com.example.oa.business.document.support.ArchiveCategory;
import com.example.oa.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 档案登记（B63）：取号 + 插台账，一个短事务。
 * <p>
 * 独立成类是为了让 {@code ArchiveService#rebuild} 也能走代理拿到 {@code REQUIRES_NEW}
 * 事务（同类自调用不会过代理，一个文件失败会毒死整批）。
 * <p>
 * 幂等：{@code doc_archive.file_id} 唯一，重复登记直接返回已有行——事件重放、rebuild 都安全。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ArchiveRegistrar {

    private static final int TITLE_MAX = 200;

    private final DocArchiveMapper archiveMapper;
    private final DocArchiveSeqMapper seqMapper;
    private final DocFileMapper docFileMapper;
    private final DocTemplateMapper templateMapper;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public DocArchive archive(Long fileId, Long templateId, String generatedBy,
                              Boolean verifyValid, String signerId, String certFingerprint) {
        if (fileId == null) {
            throw new BusinessException("归档失败：fileId 为空");
        }
        DocArchive existing = findByFileId(fileId);
        if (existing != null) {
            log.info("文件已归档，跳过: fileId={}, archiveNo={}", fileId, existing.getArchiveNo());
            return existing;
        }

        DocFile file = docFileMapper.selectById(fileId);
        if (file == null) {
            throw new BusinessException("归档失败：文件不存在 " + fileId);
        }
        DocTemplate template = templateId == null ? null : templateMapper.selectById(templateId);
        String category = ArchiveCategory.of(template == null ? null : template.getDocType());
        LocalDate baseDate = file.getCreatedAt() == null
                ? LocalDate.now()
                : file.getCreatedAt().toLocalDate();
        int retentionYears = ArchiveCategory.retentionYears(category);

        DocArchive archive = new DocArchive();
        archive.setArchiveNo(nextArchiveNo(category, baseDate.getYear()));
        archive.setFileId(fileId);
        archive.setTemplateId(templateId);
        archive.setTemplateCode(template == null ? null : template.getCode());
        archive.setTemplateName(template == null ? null : template.getName());
        archive.setTitle(titleOf(template, file, baseDate));
        archive.setCategory(category);
        archive.setGeneratedBy(truncate(generatedBy, 64));
        archive.setSignerId(truncate(signerId, 64));
        archive.setCertFingerprint(truncate(certFingerprint, 64));
        archive.setVerifyValid(Boolean.TRUE.equals(verifyValid) ? 1 : 0);
        archive.setRetentionYears(retentionYears);
        archive.setDueDate(ArchiveCategory.dueDate(baseDate, retentionYears));
        archive.setStatus(DocArchive.STATUS_ARCHIVED);
        archive.setCreatedAt(LocalDateTime.now());
        archive.setUpdatedAt(LocalDateTime.now());

        try {
            archiveMapper.insert(archive);
        } catch (DuplicateKeyException e) {
            // 并发：另一个事务刚登记了同一 file_id
            DocArchive race = findByFileId(fileId);
            if (race != null) {
                return race;
            }
            throw e;
        }
        log.info("归档登记完成: fileId={}, archiveNo={}, category={}, dueDate={}",
                fileId, archive.getArchiveNo(), category, archive.getDueDate());
        return archive;
    }

    /**
     * 原子取号。用 {@code SELECT ... FOR UPDATE} 锁住 (category, year) 行；
     * 首次取号时若并发插入撞主键，重试一次改走递增分支。
     */
    private String nextArchiveNo(String category, int year) {
        for (int attempt = 0; attempt < 2; attempt++) {
            Integer current = seqMapper.selectForUpdate(category, year);
            if (current == null) {
                try {
                    seqMapper.insertRow(category, year, 1);
                    return ArchiveCategory.archiveNo(category, year, 1);
                } catch (DuplicateKeyException e) {
                    if (attempt == 0) {
                        continue;
                    }
                    throw e;
                }
            }
            int next = current + 1;
            seqMapper.updateNext(category, year, next);
            return ArchiveCategory.archiveNo(category, year, next);
        }
        throw new BusinessException("档案号取号失败");
    }

    private DocArchive findByFileId(Long fileId) {
        List<DocArchive> rows = archiveMapper.selectList(new QueryWrapper<DocArchive>()
                .eq("file_id", fileId).last("LIMIT 1"));
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** 题名默认「模板名 + 生成日期」；补登记没有模板时退化为文件名（去扩展名）。 */
    private static String titleOf(DocTemplate template, DocFile file, LocalDate baseDate) {
        String base;
        if (template != null && template.getName() != null && !template.getName().isBlank()) {
            base = template.getName();
        } else {
            base = file.getFileName() == null ? "未命名文件" : file.getFileName();
            int dot = base.lastIndexOf('.');
            if (dot > 0) {
                base = base.substring(0, dot);
            }
        }
        return truncate(base + " " + baseDate, TITLE_MAX);
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
