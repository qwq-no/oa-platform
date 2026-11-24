package com.example.oa.business.document.extract.model;

import lombok.Data;

/**
 * 一段正文（非表格）。
 * <p>
 * 真实单证里约三分之一是"标签 + 空格/下划线"的段落式表单（托书、切结书、申报单），
 * 这类文档没有 {@code <w:tbl>}，只靠表格解析会安静地返回零字段。
 */
@Data
public class ParagraphLine {

    /** 段落序号，从 0 开始，用于回溯位置 */
    private final int index;
    private final String text;

    public ParagraphLine(int index, String text) {
        this.index = index;
        this.text = text;
    }
}
