package com.example.oa.business.document.extract.model;

/**
 * 取值方向。
 * <p>
 * HORIZONTAL：值在标签的右侧同一行（常见于"字段 | 值"两列表）。
 * VERTICAL：值在标签的下方同一列（常见于表头在上、字段竖排的表格）。
 */
public enum TableDirection {
    HORIZONTAL,
    VERTICAL
}
