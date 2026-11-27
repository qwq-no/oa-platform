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
