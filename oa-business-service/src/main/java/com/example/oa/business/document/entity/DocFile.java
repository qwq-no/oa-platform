package com.example.oa.business.document.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 上传或生成的文件。文件实体不入库，库里只存相对路径与摘要。 */
@TableName("doc_file")
@Data
public class DocFile {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String fileName;
    private String filePath;
    private String sha256;
    private Long sizeBytes;
    private String mime;
    private String uploaderId;
    private Long deptId;
    private Integer deleted;
    private LocalDateTime createdAt;
}
