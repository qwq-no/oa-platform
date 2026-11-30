package com.example.oa.business.document.render;

import lombok.extern.slf4j.Slf4j;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 按段落字符区间写回 docx——不依赖 {@code ${占位符}}。
 * <p>
 * 段落序号与 {@link com.example.oa.business.document.extract.DocGridParser} 一致：
 * 按 {@code doc.getBodyElements()} 顺序数段落，空段落也占一个号。
 * <p>
 * 替换时保留被替换位置那个 run 的样式（字号、字体、加粗），只改文字，
 * 所以"模板里这块是什么格式，填进去的值就是什么格式"。值里的换行写成 {@code <w:br/>}，
 * 由 Word 负责断行——不需要我们算坐标。
 */
@Slf4j
@Component
public class DocxTextWriter {

    /**
     * 一次文本替换。
     *
     * @param paragraphIndex 正文段落序号（从 0 开始，空段落也计入）
     * @param charStart      段落纯文本内的起始字符位置
     * @param charLen        被替换的长度；0 表示插在 charStart 处，不删字
     * @param text           要写入的值，可含 \n
     */
    public record TextEdit(int paragraphIndex, int charStart, int charLen, String text,
                           String fontFamily, Float fontSize, Boolean bold, String color) {
    }

    /**
     * 单元格内的文本编辑。
     * <p>
     * 坐标是<b>物理</b>行列（{@code table.getRow(r).getCell(c)}），不是逻辑网格：
     * 合并单元格下两者不一致，而锚点在单元格文本里拿到的偏移本身就是按物理格算的。
     *
     * @param charStart 相对"整格文本"（各段落文本首尾相连）的偏移
     */
    public record CellEdit(int tableIndex, int row, int col, int charStart, int charLen, String text,
                           String fontFamily, Float fontSize, Boolean bold, String color) {
    }

    /** 按物理行列改写单元格文本；同一格多处编辑从右往左做 */
    public byte[] writeCells(byte[] docx, List<CellEdit> edits) throws IOException {
        if (edits == null || edits.isEmpty()) {
            return docx;
        }
        Map<String, List<CellEdit>> byCell = new TreeMap<>();
        for (CellEdit edit : edits) {
            byCell.computeIfAbsent(edit.tableIndex() + "-" + edit.row() + "-" + edit.col(),
                    k -> new ArrayList<>()).add(edit);
        }

        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(docx));
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            List<XWPFTable> tables = doc.getTables();
            for (List<CellEdit> cellEdits : byCell.values()) {
                CellEdit any = cellEdits.get(0);
                if (any.tableIndex() < 0 || any.tableIndex() >= tables.size()) {
                    log.warn("表格序号越界，跳过: {}", any.tableIndex());
                    continue;
                }
                List<XWPFTableRow> rows = tables.get(any.tableIndex()).getRows();
                if (any.row() < 0 || any.row() >= rows.size()) {
                    log.warn("行号越界，跳过: {} 行{}", any.tableIndex(), any.row());
                    continue;
                }
                List<XWPFTableCell> cells = rows.get(any.row()).getTableCells();
                if (any.col() < 0 || any.col() >= cells.size()) {
                    log.warn("列号越界，跳过: {} 行{} 列{}", any.tableIndex(), any.row(), any.col());
                    continue;
                }
                XWPFTableCell cell = cells.get(any.col());
                List<CellEdit> sorted = new ArrayList<>(cellEdits);
                sorted.sort(Comparator.comparingInt(CellEdit::charStart).reversed());
                for (CellEdit edit : sorted) {
                    applyToCell(cell, edit);
                }
            }
            doc.write(out);
            return out.toByteArray();
        }
    }

    private void applyToCell(XWPFTableCell cell, CellEdit edit) {
        List<XWPFParagraph> paragraphs = cell.getParagraphs();
        if (paragraphs.isEmpty()) {
            return;
        }
        int cursor = 0;
        for (XWPFParagraph paragraph : paragraphs) {
            String text = paragraph.getText();
            int length = text == null ? 0 : text.length();
            int start = edit.charStart() - cursor;
            int end = start + Math.max(0, edit.charLen());
            boolean coversStart = start >= 0 && start <= length;
            if (coversStart) {
                // 限制在本段内，跨段的替换先不支持（表单里一格里通常只有一行标签）
                int localStart = Math.min(start, length);
                int localEnd = Math.min(Math.max(end, localStart), length);
                apply(paragraph, new TextEdit(0, localStart, localEnd - localStart, edit.text(),
                        edit.fontFamily(), edit.fontSize(), edit.bold(), edit.color()));
                return;
            }
            cursor += length;
        }
        log.warn("单元格内偏移越界，跳过: 偏移 {}", edit.charStart());
    }

    public byte[] write(byte[] docx, List<TextEdit> edits) throws IOException {
        if (edits == null || edits.isEmpty()) {
            return docx;
        }
        Map<Integer, List<TextEdit>> byParagraph = new TreeMap<>();
        for (TextEdit edit : edits) {
            byParagraph.computeIfAbsent(edit.paragraphIndex(), k -> new ArrayList<>()).add(edit);
        }

        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(docx));
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            List<XWPFParagraph> paragraphs = bodyParagraphs(doc);
            for (Map.Entry<Integer, List<TextEdit>> entry : byParagraph.entrySet()) {
                int index = entry.getKey();
                if (index < 0 || index >= paragraphs.size()) {
                    log.warn("段落序号越界，跳过: {}（共 {} 段）", index, paragraphs.size());
                    continue;
                }
                XWPFParagraph paragraph = paragraphs.get(index);
                // 从右往左写，前面的字符位置才不会被后面的替换推乱
                List<TextEdit> list = new ArrayList<>(entry.getValue());
                list.sort(Comparator.comparingInt(TextEdit::charStart).reversed());
                for (TextEdit edit : list) {
                    apply(paragraph, edit);
                }
            }
            doc.write(out);
            return out.toByteArray();
        }
    }

    /** 与 DocGridParser 同口径：只数正文段落，空段落也占序号 */
    private List<XWPFParagraph> bodyParagraphs(XWPFDocument doc) {
        List<XWPFParagraph> paragraphs = new ArrayList<>();
        for (IBodyElement element : doc.getBodyElements()) {
            if (element instanceof XWPFParagraph p) {
                paragraphs.add(p);
            }
        }
        return paragraphs;
    }

    private void apply(XWPFParagraph paragraph, TextEdit edit) {
        String full = paragraph.getText();
        int start = Math.max(0, Math.min(edit.charStart(), full.length()));
        int end = Math.max(start, Math.min(start + Math.max(0, edit.charLen()), full.length()));
        String value = edit.text() == null ? "" : edit.text();

        List<XWPFRun> runs = paragraph.getRuns();
        if (runs.isEmpty()) {
            XWPFRun run = paragraph.createRun();
            writeText(run, value);
            applyStyle(run, edit);
            return;
        }

        XWPFRun firstRun = null;
        XWPFRun lastRun = null;
        int firstIndex = -1;
        int lastIndex = -1;
        int firstLocalStart = 0;
        int lastLocalEnd = 0;

        int pos = 0;
        for (int i = 0; i < runs.size(); i++) {
            XWPFRun run = runs.get(i);
            String text = textOf(run);
            int runStart = pos;
            int runEnd = pos + text.length();
            if (firstRun == null && start <= runEnd) {
                firstRun = run;
                firstIndex = i;
                firstLocalStart = start - runStart;
            }
            if (end <= runEnd && lastRun == null && start >= runStart) {
                lastRun = run;
                lastIndex = i;
                lastLocalEnd = end - runStart;
            }
            pos = runEnd;
        }

        // 位置落在所有文字之后（例如段尾插入）
        if (firstRun == null) {
            XWPFRun run = paragraph.createRun();
            writeText(run, value);
            applyStyle(run, edit);
            return;
        }
        if (lastRun == null) {
            lastRun = runs.get(runs.size() - 1);
            lastIndex = runs.size() - 1;
            lastLocalEnd = textOf(lastRun).length();
        }

        if (firstIndex == lastIndex) {
            String original = textOf(firstRun);
            String merged = original.substring(0, Math.min(firstLocalStart, original.length()))
                    + value
                    + original.substring(Math.min(lastLocalEnd, original.length()));
            writeText(firstRun, merged);
            applyStyle(firstRun, edit);
            return;
        }

        // 跨多个 run：第一段留前缀 + 值，中间清空，最后一段留后缀
        String firstOriginal = textOf(firstRun);
        writeText(firstRun, firstOriginal.substring(0, Math.min(firstLocalStart, firstOriginal.length())) + value);
        applyStyle(firstRun, edit);
        for (int i = firstIndex + 1; i < lastIndex; i++) {
            writeText(runs.get(i), "");
        }
        String lastOriginal = textOf(lastRun);
        writeText(lastRun, lastOriginal.substring(Math.min(lastLocalEnd, lastOriginal.length())));
    }

    /** 写文本，值里的换行写成 <w:br/>，让 Word 自己断行 */
    private void writeText(XWPFRun run, String text) {
        String value = text == null ? "" : text;
        String[] parts = value.split("\n", -1);
        run.setText(parts[0], 0);
        for (int i = 1; i < parts.length; i++) {
            run.addBreak();
            run.setText(parts[i], i);
        }
    }

    private void applyStyle(XWPFRun run, TextEdit edit) {
        if (edit.fontFamily() != null && !edit.fontFamily().isBlank()) {
            run.setFontFamily(edit.fontFamily());
        }
        if (edit.fontSize() != null && edit.fontSize() > 0) {
            run.setFontSize(Math.round(edit.fontSize()));
        }
        if (edit.bold() != null) {
            run.setBold(edit.bold());
        }
        if (edit.color() != null && !edit.color().isBlank()) {
            run.setColor(edit.color().replace("#", ""));
        }
    }

    private String textOf(XWPFRun run) {
        String text = run.text();
        return text == null ? "" : text;
    }
}
