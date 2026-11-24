package com.example.oa.business.document.extract.model;

import lombok.Data;

/**
 * 逻辑单元格。
 * <p>
 * 坐标是"归一化之后"的：{@code row} 是逻辑行号，{@code col} 是逻辑起始列。
 * 横向合并只算一个单元格，用 {@code span} 表示占了几列；
 * 纵向合并把续行并入主单元格，用 {@code rowSpan} 表示续了几行。
 */
@Data
public class GridCell {

    private int row;
    private int col;
    /** 横向占列数，未合并为 1 */
    private int span = 1;
    /** 纵向续行数，未合并为 1 */
    private int rowSpan = 1;
    private String text = "";

    public GridCell() {
    }

    public GridCell(int row, int col, String text) {
        this.row = row;
        this.col = col;
        this.text = text;
    }

    /** 该单元格覆盖的列区间为 [col, col + span) */
    public int endCol() {
        return col + span;
    }

    public boolean covers(int r, int c) {
        return r >= row && r < row + rowSpan && c >= col && c < col + span;
    }

    public boolean hasText() {
        return text != null && !text.isBlank();
    }
}
