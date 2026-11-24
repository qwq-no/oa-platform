package com.example.oa.business.document.extract.model;

import lombok.Data;

/**
 * 一次字段抽取的结果，带可回溯的位置。
 * <p>
 * {@code t/r/c} 指向逻辑单元格，前端据此高亮原文；没有证据的结果不应存在。
 */
@Data
public class FieldHit {

    private String fieldKey;
    private String quote;

    private int tableIndex;
    private int row;
    private int col;
    private int span = 1;
    private int rowSpan = 1;

    private double confidence;
    private MatchType matchType;

    public enum MatchType {
        /** 标签精确匹配 */
        LABEL_EXACT,
        /** 标签包含匹配 */
        LABEL_CONTAINS,
        /** 正则兜底 */
        REGEX,
        /** 模型语义匹配（候选编号由服务端回填原文） */
        SEMANTIC
    }

    public static FieldHit of(String fieldKey, GridCell cell, double confidence, MatchType type) {
        FieldHit hit = new FieldHit();
        hit.setFieldKey(fieldKey);
        hit.setQuote(cell.getText());
        hit.setRow(cell.getRow());
        hit.setCol(cell.getCol());
        hit.setSpan(cell.getSpan());
        hit.setRowSpan(cell.getRowSpan());
        hit.setConfidence(confidence);
        hit.setMatchType(type);
        return hit;
    }
}
