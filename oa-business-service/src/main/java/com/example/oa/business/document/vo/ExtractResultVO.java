package com.example.oa.business.document.vo;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 一次抽取的完整结果，供前端校对台展示。 */
@Data
public class ExtractResultVO {

    private Long taskId;
    private Long fileId;
    private Long templateId;
    private String docType;
    private String status;
    private String extractorVersion;
    private String extractionMode;
    private String textHash;

    private List<ExtractItemVO> items = new ArrayList<>();
    /** 未识别字段的键，与 items 中的 UNRECOGNIZED 对应 */
    private List<String> unrecognized = new ArrayList<>();
    /** 全未识别时的提示，避免被误读成"文件里没有内容" */
    private String notice;
}
