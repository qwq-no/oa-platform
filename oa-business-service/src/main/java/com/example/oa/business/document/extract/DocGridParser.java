package com.example.oa.business.document.extract;

import com.example.oa.business.document.extract.model.GridCell;
import com.example.oa.business.document.extract.model.GridTable;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTDecimalNumber;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTc;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTcPr;
import org.springframework.stereotype.Component;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;

/**
 * docx → 逻辑网格。
 * <p>
 * 只处理顶层表格（嵌套表暂不展开）。合并单元格在此一次性归一：
 * 横向合并按 {@code gridSpan} 记 {@code span}，纵向合并把续行并入主单元格记 {@code rowSpan}，
 * 保证后续按 {@code t/r/c} 取值时不会因为合并而产生错位或重复计数。
 */
@Slf4j
@Component
public class DocGridParser {

    public List<GridTable> parse(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            return parse(in);
        }
    }

    public List<GridTable> parse(InputStream in) throws IOException {
        return parseAll(in).getTables();
    }

    /**
     * 解析出表格网格与正文段落。
     * <p>
     * 段落也要收：托书、切结书一类表单没有表格，只有"标签：值"的段落，
     * 只解析表格会让这类文件零命中且不报错。
     */
    public DocModel parseAll(InputStream in) throws IOException {
        try (XWPFDocument doc = new XWPFDocument(in)) {
            DocModel model = new DocModel();
            int paragraphIndex = 0;
            for (org.apache.poi.xwpf.usermodel.IBodyElement element : doc.getBodyElements()) {
                if (element instanceof org.apache.poi.xwpf.usermodel.XWPFParagraph p) {
                    String text = cleanParagraph(p.getText());
                    if (!text.isEmpty()) {
                        model.getParagraphs().add(new com.example.oa.business.document.extract.model.ParagraphLine(
                                paragraphIndex, text));
                    }
                    paragraphIndex++;
                } else if (element instanceof org.apache.poi.xwpf.usermodel.XWPFTable table) {
                    GridTable grid = toGrid(table);
                    grid.setIndex(model.getTables().size());
                    model.getTables().add(grid);
                }
            }
            return model;
        }
    }

    public List<GridTable> parse(XWPFDocument doc) {
        List<GridTable> tables = new ArrayList<>();
        List<XWPFTable> bodyTables = doc.getTables();
        for (int i = 0; i < bodyTables.size(); i++) {
            GridTable table = toGrid(bodyTables.get(i));
            table.setIndex(i);
            tables.add(table);
        }
        return tables;
    }

    private GridTable toGrid(XWPFTable table) {
        GridTable grid = new GridTable();
        List<XWPFTableRow> rows = table.getRows();
        int maxCol = 0;

        for (int r = 0; r < rows.size(); r++) {
            int c = 0;
            for (XWPFTableCell cell : rows.get(r).getTableCells()) {
                CTTc tc = cell.getCTTc();
                CTTcPr pr = tc.getTcPr();
                int span = gridSpan(pr);

                if (isVerticalContinue(pr)) {
                    // 纵向合并的续行：并入上方主单元格，不新增逻辑单元格
                    GridCell owner = covering(grid, r - 1, c);
                    if (owner != null) {
                        owner.setRowSpan(owner.getRowSpan() + 1);
                    } else {
                        // 容错：找不到主单元格时按普通单元格处理，避免丢内容
                        GridCell orphan = new GridCell(r, c, normalize(cell.getText()));
                        orphan.setSpan(span);
                        grid.addCell(orphan);
                    }
                } else {
                    GridCell gc = new GridCell(r, c, normalize(cell.getText()));
                    gc.setSpan(span);
                    grid.addCell(gc);
                }
                c += span;
            }
            maxCol = Math.max(maxCol, c);
        }

        grid.setRowCount(rows.size());
        grid.setColCount(maxCol);
        return grid;
    }

    private GridCell covering(GridTable grid, int row, int col) {
        if (row < 0) {
            return null;
        }
        return grid.covering(row, col);
    }

    private int gridSpan(CTTcPr pr) {
        if (pr == null || !pr.isSetGridSpan()) {
            return 1;
        }
        CTDecimalNumber span = pr.getGridSpan();
        BigInteger val = span.getVal();
        return val == null ? 1 : Math.max(1, val.intValue());
    }

    /**
     * 是否为纵向合并的续行。OOXML 中 {@code <w:vMerge/>} 不带 val 时语义为 continue。
     */
    private boolean isVerticalContinue(CTTcPr pr) {
        if (pr == null || !pr.isSetVMerge()) {
            return false;
        }
        Object val = pr.getVMerge().getVal();
        if (val == null) {
            return true;
        }
        return String.valueOf(val).toLowerCase().contains("continue");
    }

    /**
     * 段落清洗：只去不可见字符并 trim，<b>保留连续空格</b>。
     * <p>
     * 段落式表单靠连续空格分隔多个"标签：值"，折叠空格会把分隔信息抹掉。
     */
    private String cleanParagraph(String text) {
        if (text == null) {
            return "";
        }
        return text.replace('\u00A0', ' ')
                .replace("\u200B", "")
                .replace("\r", "")
                .trim();
    }

    /** 去零宽字符、不换行空格，折叠空白；段落之间保留换行 */
    private String normalize(String text) {        if (text == null) {
            return "";
        }
        String s = text.replace('\u00A0', ' ')
                .replace("\u200B", "")
                .replace("\r", "");
        String[] lines = s.split("\n");
        StringBuilder sb = new StringBuilder();
        for (String line : lines) {
            String trimmed = line.trim().replaceAll("[ \\t]{2,}", " ");
            if (trimmed.isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(trimmed);
        }
        return sb.toString();
    }
}
