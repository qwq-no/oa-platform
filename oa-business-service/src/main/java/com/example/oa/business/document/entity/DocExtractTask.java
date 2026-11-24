package com.example.oa.business.document.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 抽取任务。{@code idemKey} 唯一，重复提交不会重复建任务。 */
@TableName("doc_extract_task")
@Data
public class DocExtractTask {

    public static final String PENDING = "PENDING";
    public static final String PROCESSING = "PROCESSING";
    public static final String SUCCESS = "SUCCESS";
    public static final String FAILED = "FAILED";

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long fileId;
    private String docType;
    private Long templateId;
    private String status;
    private String idemKey;
    private String errorMsg;
    private Long costMs;
    private String createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
