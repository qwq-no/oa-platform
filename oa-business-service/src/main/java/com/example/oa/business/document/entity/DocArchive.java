package com.example.oa.business.document.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 档案台账（B63）。生成成功即登记，{@code file_id} 唯一做幂等键；撤销只改状态，不删行。
 */
@TableName("doc_archive")
@Data
public class DocArchive {

    public static final String STATUS_ARCHIVED = "archived";
    public static final String STATUS_VOID = "void";

    @TableId(type = IdType.AUTO)
    private Long id;

    private String archiveNo;
    private Long fileId;
    private Long templateId;
    private String templateCode;
    private String templateName;
    private String title;
    /** GW=公文 / DJ=单证 */
    private String category;
    private String generatedBy;
    private String signerId;
    private String certFingerprint;
    /** 1=验签通过；0=未签或验签失败 */
    private Integer verifyValid;
    /** 30 / 10 / 0=永久 */
    private Integer retentionYears;
    private LocalDate dueDate;
    private String status;
    private LocalDateTime notifiedAt;
    private String remark;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
