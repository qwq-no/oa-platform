package com.example.oa.business.document.vo;

import com.example.oa.business.document.entity.DocArchive;
import com.example.oa.business.document.entity.DocFile;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 档案台账出参（B63）。**不返回 file_path**（避免泄漏服务器路径），只给 fileId 与下载链接。
 */
@Data
public class ArchiveVO {

    private Long id;
    private String archiveNo;
    private Long fileId;
    private String fileName;
    private Long fileSizeBytes;
    private String mime;
    private String downloadUrl;

    private String title;
    private String category;
    private Long templateId;
    private String templateCode;
    private String templateName;
    private String generatedBy;
    /** 生成人姓名（B80）：{@code generated_by} 解析得到；解析不到（含 {@code system}）为 {@code null}。 */
    private String generatedByName;

    private String signerId;
    private String certFingerprint;
    private boolean verifyValid;

    private Integer retentionYears;
    private LocalDate dueDate;
    private String status;
    private LocalDateTime notifiedAt;
    private String remark;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public static ArchiveVO of(DocArchive archive, DocFile file) {
        ArchiveVO vo = new ArchiveVO();
        vo.setId(archive.getId());
        vo.setArchiveNo(archive.getArchiveNo());
        vo.setFileId(archive.getFileId());
        vo.setDownloadUrl("/api/document/archive/" + archive.getId() + "/download");
        vo.setTitle(archive.getTitle());
        vo.setCategory(archive.getCategory());
        vo.setTemplateId(archive.getTemplateId());
        vo.setTemplateCode(archive.getTemplateCode());
        vo.setTemplateName(archive.getTemplateName());
        vo.setGeneratedBy(archive.getGeneratedBy());
        vo.setSignerId(archive.getSignerId());
        vo.setCertFingerprint(archive.getCertFingerprint());
        vo.setVerifyValid(archive.getVerifyValid() != null && archive.getVerifyValid() == 1);
        vo.setRetentionYears(archive.getRetentionYears());
        vo.setDueDate(archive.getDueDate());
        vo.setStatus(archive.getStatus());
        vo.setNotifiedAt(archive.getNotifiedAt());
        vo.setRemark(archive.getRemark());
        vo.setCreatedAt(archive.getCreatedAt());
        vo.setUpdatedAt(archive.getUpdatedAt());
        if (file != null) {
            vo.setFileName(file.getFileName());
            vo.setFileSizeBytes(file.getSizeBytes());
            vo.setMime(file.getMime());
        }
        return vo;
    }
}
