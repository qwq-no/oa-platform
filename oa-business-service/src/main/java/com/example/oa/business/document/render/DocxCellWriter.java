package com.example.oa.business.document.render;

import com.example.oa.common.exception.BusinessException;
import lombok.Builder;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.xwpf.usermodel.ParagraphAlignment;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTDecimalNumber;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTcPr;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.util.List;

/**
 * 按逻辑坐标往 docx 表格单元格里写值。
 * <p>
 * 为什么不直接往 XML 里塞文字：合并单元格会让"逻辑行列"与"XML 行列"错位。
 * 这里用与抽取完全相同的归一化规则重建坐标映射，保证"抽到哪个格，就写回哪个格"。
 */
@Slf4j
@Component
public class DocxCellWriter {

    @Data
    @Builder
    public static class CellText {
        private int t;
        private int r;
        private int c;
        private String text;
        private String fontFamily;
        private Float fontSize;
        private boolean bold;
        private String align;
        private String color;
    }

    /** 在"标签段落"末尾追加值：标签在同一个段落里、且以冒号结尾时用 */
    public record LabelText(String label, String text, String fontFamily, Float fontSize,
                            boolean bold, String color, boolean newLine) {
    }

    /**
     * 把值接到"某某："这类标签后面，位置由 Word 排版决定。
     * <p>
     * 只处理段落里以冒号结尾的标签（{@code 订舱操作：} → {@code 订舱操作：20}）；
     * 表头那种"标签在上一行、空格在下一行"的情况交给单元格/文本框处理。
     */
    public record AppendResult(byte[] docx, java.util.Set<String> handled) {
    }

    public AppendResult appendAfterLabel(byte[] docx, List<LabelText> items) {
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(docx));
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            java.util.Set<String> handled = new java.util.HashSet<>();
            for (LabelText item : items) {
                String want = com.example.oa.business.document.extract.DirectionResolver
                        .compactLabel(item.label());
                if (want.isEmpty()) {
                    continue;
                }
                XWPFParagraph hit = null;
                if (item.newLine()) {
                    // 表头型：整格文字匹配后写在该格"最后一段"，
                    // 这样多行表头（"Kind of packages..." / "(包装类型与货名)"）的值落在标签块下方
                    hit = lastParagraphOfCellContaining(doc, want);
                } else {
                    // "标签：" 型：找以冒号结尾、且包含该标签的段落，值接在同一行后面
                    java.util.List<XWPFParagraph> candidates = new java.util.ArrayList<>();
                    for (XWPFTable table : doc.getTables()) {
                        for (XWPFTableRow row : table.getRows()) {
                            for (XWPFTableCell cell : row.getTableCells()) {
                                candidates.addAll(cell.getParagraphs());
                            }
                        }
                    }
                    candidates.addAll(doc.getParagraphs());
                    for (XWPFParagraph p : candidates) {
                        String text = p.getText() == null ? "" : p.getText().trim();
                        if (text.isEmpty() || !(text.endsWith("：") || text.endsWith(":"))) {
                            continue;
                        }
                        String normalized = com.example.oa.business.document.extract.DirectionResolver
                                .compactLabel(text);
                        if (normalized.contains(want)) {
                            hit = p;
                            break;
                        }
                    }
                }
                if (hit == null) {
                    log.warn("没找到可追加的标签段落: {}", item.label());
                    continue;
                }
                XWPFRun run = hit.createRun();
                if (item.newLine()) {
                    // 标签和值在同一个合并单元格里：换一行写，仍然是 Word 原生排版
                    run.addBreak();
                }
                run.setText(item.text());
                run.setBold(item.bold());
                if (item.fontFamily() != null && !item.fontFamily().isBlank()) {
                    run.setFontFamily(item.fontFamily());
                }
                if (item.fontSize() != null && item.fontSize() > 0) {
                    run.setFontSize(Math.round(item.fontSize()));
                }
                if (item.color() != null && !item.color().isBlank()) {
                    run.setColor(item.color().replace("#", ""));
                }
                handled.add(item.label());
            }
            doc.write(out);
            return new AppendResult(out.toByteArray(), handled);
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("追加标签值失败", e);
            throw new BusinessException("写入文档失败: " + e.getMessage());
        }
    }

    /**
     * 追加写：保留单元格原有文字，把值接在后面（"订舱操作：" → "订舱操作：20"）。
     * <p>
     * 和 {@link #write} 的区别是不清空原内容，所以标签的字体字号都还在，
     * 排版完全交给 Word，比浮动文本框稳（WPS / Word / LibreOffice 表现一致）。
     */
    public byte[] append(byte[] docx, List<CellText> items) {
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(docx));
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            for (CellText item : items) {
                if (item.getText() == null || item.getText().isBlank()) {
                    continue;
                }
                XWPFTableCell cell = locate(doc, item.getT(), item.getR(), item.getC());
                if (cell == null) {
                    log.warn("单元格不存在，跳过 t={} r={} c={}", item.getT(), item.getR(), item.getC());
                    continue;
                }
                XWPFParagraph paragraph = cell.getParagraphs().isEmpty()
                        ? cell.addParagraph()
                        : cell.getParagraphs().get(cell.getParagraphs().size() - 1);
                if (item.getAlign() != null) {
                    try {
                        paragraph.setAlignment(org.apache.poi.xwpf.usermodel.ParagraphAlignment
                                .valueOf(item.getAlign().toUpperCase()));
                    } catch (IllegalArgumentException ignored) {
                        // 非法对齐名忽略，保持原样
                    }
                }
                XWPFRun run = paragraph.createRun();
                run.setText(item.getText());
                run.setBold(item.isBold());
                if (item.getFontFamily() != null && !item.getFontFamily().isBlank()) {
                    run.setFontFamily(item.getFontFamily());
                }
                if (item.getFontSize() != null && item.getFontSize() > 0) {
                    run.setFontSize(Math.round(item.getFontSize()));
                }
                if (item.getColor() != null && !item.getColor().isBlank()) {
                    run.setColor(item.getColor().replace("#", ""));
                }
            }
            doc.write(out);
            return out.toByteArray();
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("追加写入单元格失败", e);
            throw new BusinessException("写入文档失败: " + e.getMessage());
        }
    }

    /** 整格文字（多段拼接）能匹配上标签时，返回该格最后一段 */
    private XWPFParagraph lastParagraphOfCellContaining(XWPFDocument doc, String want) {
        for (XWPFTable table : doc.getTables()) {
            for (XWPFTableRow row : table.getRows()) {
                for (XWPFTableCell cell : row.getTableCells()) {
                    String cellText = cell.getText();
                    if (cellText == null || cellText.isBlank()) {
                        continue;
                    }
                    String compact = com.example.oa.business.document.extract.DirectionResolver
                            .compactLabel(cellText);
                    if (!compact.contains(want)) {
                        continue;
                    }
                    java.util.List<XWPFParagraph> ps = cell.getParagraphs();
                    if (!ps.isEmpty()) {
                        return ps.get(ps.size() - 1);
                    }
                }
            }
        }
        return null;
    }

    /** 一行里某个单元格的列区间 + 横向占比（0~1） */
    public record ColumnSpan(int colStart, int colEnd, double xStart, double xEnd) {
    }

    /**
     * 算一张表某一行的列区间与横向占比：按 {@code tcW} 累加。
     * <p>
     * 用途：用户画的框有横向位置，可以在"标签跨多列"时判断值该落到哪一列，
     * 不用笼统地塞回标签格。
     */
    public java.util.List<ColumnSpan> columnSpans(byte[] docx, int tableIndex, int rowIndex) {
        java.util.List<ColumnSpan> out = new java.util.ArrayList<>();
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(docx))) {
            java.util.List<XWPFTable> tables = doc.getTables();
            if (tableIndex < 0 || tableIndex >= tables.size()) {
                return out;
            }
            java.util.List<XWPFTableRow> rows = tables.get(tableIndex).getRows();
            if (rowIndex < 0 || rowIndex >= rows.size()) {
                return out;
            }
            java.util.List<XWPFTableCell> cells = rows.get(rowIndex).getTableCells();
            java.util.List<Long> widths = new java.util.ArrayList<>();
            java.util.List<Integer> spans = new java.util.ArrayList<>();
            long total = 0;
            for (XWPFTableCell cell : cells) {
                long w = cellWidth(cell);
                int span = gridSpan(cell.getCTTc().getTcPr());
                widths.add(w);
                spans.add(span);
                total += w;
            }
            if (total <= 0) {
                return out;
            }
            double cursor = 0;
            int col = 0;
            for (int i = 0; i < cells.size(); i++) {
                double frac = (double) widths.get(i) / total;
                int span = spans.get(i);
                out.add(new ColumnSpan(col, col + span, cursor, cursor + frac));
                cursor += frac;
                col += span;
            }
        } catch (Exception e) {
            log.warn("算列宽失败: {}", e.getMessage());
        }
        return out;
    }

    /** 单元格宽度（twip）；取不到给默认值，保证比例还能算 */
    private long cellWidth(XWPFTableCell cell) {
        try {
            var pr = cell.getCTTc().getTcPr();
            if (pr != null && pr.getTcW() != null) {
                Object w = pr.getTcW().getW();
                if (w != null) {
                    long v = Long.parseLong(String.valueOf(w).trim());
                    if (v > 0) {
                        return v;
                    }
                }
            }
        } catch (Exception ignored) {
            // 取不到按默认
        }
        return 1200;
    }

    public byte[] write(byte[] docx, List<CellText> items) {
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(docx));
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {

            for (CellText item : items) {
                if (item.getText() == null || item.getText().isBlank()) {
                    continue;
                }
                XWPFTableCell cell = locate(doc, item.getT(), item.getR(), item.getC());
                if (cell == null) {
                    log.warn("单元格不存在，跳过 t={} r={} c={}", item.getT(), item.getR(), item.getC());
                    continue;
                }
                apply(cell, item);
            }

            doc.write(out);
            return out.toByteArray();
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("写入单元格失败", e);
            throw new BusinessException("写入文档失败: " + e.getMessage());
        }
    }

    /** 重建逻辑坐标 → 单元格映射（与 DocGridParser 同一套规则） */
    private XWPFTableCell locate(XWPFDocument doc, int tableIndex, int row, int col) {
        List<XWPFTable> tables = doc.getTables();
        if (tableIndex < 0 || tableIndex >= tables.size()) {
            return null;
        }
        XWPFTable table = tables.get(tableIndex);
        List<XWPFTableRow> rows = table.getRows();
        if (row < 0 || row >= rows.size()) {
            return null;
        }

        XWPFTableCell[][] owner = new XWPFTableCell[rows.size()][64];
        for (int r = 0; r < rows.size(); r++) {
            int cursor = 0;
            for (XWPFTableCell cell : rows.get(r).getTableCells()) {
                CTTcPr pr = cell.getCTTc().getTcPr();
                int span = gridSpan(pr);
                XWPFTableCell target = cell;
                if (isVerticalContinue(pr) && r > 0) {
                    XWPFTableCell above = findOwner(owner[r - 1], cursor);
                    if (above != null) {
                        target = above;
                    }
                }
                for (int i = 0; i < span && cursor + i < owner[r].length; i++) {
                    owner[r][cursor + i] = target;
                }
                cursor += span;
            }
        }
        if (col < 0 || col >= owner[row].length) {
            return null;
        }
        return owner[row][col];
    }

    private XWPFTableCell findOwner(XWPFTableCell[] rowOwners, int col) {
        if (col >= 0 && col < rowOwners.length && rowOwners[col] != null) {
            return rowOwners[col];
        }
        for (int i = col - 1; i >= 0; i--) {
            if (rowOwners[i] != null) {
                return rowOwners[i];
            }
        }
        return null;
    }

    private int gridSpan(CTTcPr pr) {
        if (pr == null || !pr.isSetGridSpan()) {
            return 1;
        }
        CTDecimalNumber span = pr.getGridSpan();
        BigInteger val = span.getVal();
        return val == null ? 1 : Math.max(1, val.intValue());
    }

    private boolean isVerticalContinue(CTTcPr pr) {
        if (pr == null || !pr.isSetVMerge()) {
            return false;
        }
        Object val = pr.getVMerge().getVal();
        return val == null || String.valueOf(val).toLowerCase().contains("continue");
    }

    /** 写入文本并套样式；保留单元格原有段落属性，只替换文字 */
    private void apply(XWPFTableCell cell, CellText item) {
        XWPFParagraph paragraph;
        if (cell.getParagraphs().isEmpty()) {
            paragraph = cell.addParagraph();
        } else {
            paragraph = cell.getParagraphs().get(0);
            // 清掉其余段落，避免出现"值 + 旧内容"两行
            for (int i = cell.getParagraphs().size() - 1; i >= 1; i--) {
                cell.removeParagraph(i);
            }
        }
        for (int i = paragraph.getRuns().size() - 1; i >= 0; i--) {
            paragraph.removeRun(i);
        }
        if (item.getAlign() != null) {
            try {
                paragraph.setAlignment(ParagraphAlignment.valueOf(item.getAlign().toUpperCase()));
            } catch (IllegalArgumentException ignored) {
                paragraph.setAlignment(ParagraphAlignment.LEFT);
            }
        }

        XWPFRun run = paragraph.createRun();
        run.setText(item.getText());
        if (item.getFontFamily() != null && !item.getFontFamily().isBlank()) {
            run.setFontFamily(item.getFontFamily());
        }
        if (item.getFontSize() != null && item.getFontSize() > 0) {
            run.setFontSize(Math.round(item.getFontSize()));
        }
        run.setBold(item.isBold());
        if (item.getColor() != null && !item.getColor().isBlank()) {
            run.setColor(item.getColor().replace("#", ""));
        }
    }
}
