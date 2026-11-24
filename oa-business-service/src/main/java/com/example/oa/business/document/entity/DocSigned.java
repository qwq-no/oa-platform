package com.example.oa.business.document.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 已签名文件。{@code certFingerprint} 说明"用哪张证书签的"。 */
@TableName("doc_signed")
@Data
public class DocSigned {

    public static final String VALID = "VALID";
    public static final String INVALID = "INVALID";
    public static final String UNKNOWN = "UNKNOWN";

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long sourceFileId;
    private String filePath;
    private String fileHash;
    private String certFingerprint;
    private String signerId;
    private LocalDateTime signedAt;
    private String verifyStatus;
    private LocalDateTime createdAt;
}
