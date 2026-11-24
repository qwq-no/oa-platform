package com.example.oa.business.document.extract.model;

import lombok.Data;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 一张表的逻辑网格。所有坐标均为归一化后的逻辑坐标。
 */
@Data
public class GridTable {

    /** 文档内表序号，从 0 开始 */
    private int index;
    private int rowCount;
    private int colCount;
    private TableDirection direction;

    private final List<GridCell> cells = new ArrayList<>();

    /** 逻辑坐标 → 单元格，仅记录起始位置 */
    private final Map<String, GridCell> cellAt = new LinkedHashMap<>();

    public void addCell(GridCell cell) {
        cells.add(cell);
        cellAt.put(key(cell.getRow(), cell.getCol()), cell);
    }

    /** 起点在 (row, col) 的单元格；被合并覆盖的位置返回 null */
    public GridCell at(int row, int col) {
        return cellAt.get(key(row, col));
    }

    /** 覆盖到 (row, col) 的单元格（包含被合并覆盖的位置） */
    public GridCell covering(int row, int col) {
        for (GridCell cell : cells) {
            if (cell.covers(row, col)) {
                return cell;
            }
        }
        return null;
    }

    public List<GridCell> cellsInRow(int row) {
        List<GridCell> list = new ArrayList<>();
        for (GridCell cell : cells) {
            if (cell.getRow() == row) {
                list.add(cell);
            }
        }
        list.sort((a, b) -> Integer.compare(a.getCol(), b.getCol()));
        return list;
    }

    public List<GridCell> cellsInCol(int col) {
        List<GridCell> list = new ArrayList<>();
        for (GridCell cell : cells) {
            if (cell.getCol() == col) {
                list.add(cell);
            }
        }
        list.sort((a, b) -> Integer.compare(a.getRow(), b.getRow()));
        return list;
    }

    /** 同一行内，位于该单元格右侧的第一个非空单元格 */
    public GridCell rightNeighbor(GridCell cell) {
        for (GridCell candidate : cellsInRow(cell.getRow())) {
            if (candidate.getCol() >= cell.endCol() && candidate.hasText()) {
                return candidate;
            }
        }
        return null;
    }

    /** 同一列内，位于该单元格下方的第一个非空单元格 */
    public GridCell downNeighbor(GridCell cell) {
        int below = cell.getRow() + cell.getRowSpan();
        for (GridCell candidate : cellsInCol(cell.getCol())) {
            if (candidate.getRow() >= below && candidate.hasText()) {
                return candidate;
            }
        }
        return null;
    }

    private static String key(int row, int col) {
        return row + ":" + col;
    }
}
