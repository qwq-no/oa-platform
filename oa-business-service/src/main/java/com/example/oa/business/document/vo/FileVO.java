package com.example.oa.business.document.vo;

import lombok.Data;

/** 文件对外视图，不暴露磁盘路径。 */
@Data
public class FileVO {

    private Long id;
    private String fileName;
    private String sha256;
    private Long sizeBytes;
    private String mime;
    private String downloadUrl;
}
