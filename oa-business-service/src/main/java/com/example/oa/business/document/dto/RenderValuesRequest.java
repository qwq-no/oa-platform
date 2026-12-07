package com.example.oa.business.document.dto;

import lombok.Data;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 按值渲染请求（B34）：不传单证、不建任务，直接把值写进模板。
 */
@Data
public class RenderValuesRequest {

    private Long templateId;

    /** docx / pdf，缺省 docx（与 /document/layout/render 的默认值一致） */
    private String format;

    /** fieldKey → 值 */
    private Map<String, String> values = new LinkedHashMap<>();
}
