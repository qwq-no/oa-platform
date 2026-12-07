package com.example.oa.business.document.dto;

import lombok.Data;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 一键生成请求（B37）：渲染 → PDF → 盖章 → 签名 → 验签，一次调用走完。
 */
@Data
public class GenerateRequest {

    private Long templateId;

    /** fieldKey → 值 */
    private Map<String, String> values = new LinkedHashMap<>();

    /** 印章方案；留空 = 不盖章（用户明确要求"可以不盖章"，不许偷偷用默认方案） */
    private Long schemeId;

    /** 是否签名，缺省 true（与前端"一步生成正式件"的默认一致） */
    private Boolean sign;

    /** pdf / docx，缺省 pdf */
    private String format;

    /** 是否额外保留渲染出的 docx（pdf 时用；docx 时本来就是交付物） */
    private Boolean keepDocx;

    /** 签名理由，可空 */
    private String reason;
}
