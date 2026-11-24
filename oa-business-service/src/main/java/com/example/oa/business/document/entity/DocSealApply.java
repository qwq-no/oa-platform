package com.example.oa.business.document.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 用印申请。状态机：DRAFT → SUBMITTED → APPROVED → USED；SUBMITTED → REJECTED。
 */
@TableName("doc_seal_apply")
@Data
public class DocSealApply {

    public static final String DRAFT = "DRAFT";
    public static final String SUBMITTED = "SUBMITTED";
    public static final String APPROVED = "APPROVED";
    public static final String REJECTED = "REJECTED";
    public static final String USED = "USED";
    public static final String CANCELED = "CANCELED";

    @TableId(type = IdType.AUTO)
    private Long id;

    private String bizNo;
    private Long fileId;
    private Long sealId;
    private String applicantId;
    private Long deptId;
    private String reason;
    private Integer copies;
    private String status;
    private String approverId;
    private LocalDateTime approvedAt;
    private String rejectReason;
    private Long stampedFileId;
    private Long signedId;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
