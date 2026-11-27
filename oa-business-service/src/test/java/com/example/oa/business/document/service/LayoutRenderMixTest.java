package com.example.oa.business.document.service;

import com.example.oa.business.document.render.DocxCellWriter;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 模板既标了定位框（单元格绑定）又留着 {@code ${占位符}} 时，两条路子要同时生效。
 * <p>
 * 对应 LayoutService 里"先写单元格、再整体渲染占位符"这一步。
 */
class LayoutRenderMixTest {

    private final DocxCellWriter cellWriter = new DocxCellWriter();

    @Test
    void 同一份模板里单元格绑定与占位符互不干扰() throws Exception {
        byte[] base = baseTemplate();

        // 第 1 步：按绑定的逻辑坐标写单元格（模拟 LayoutService 的 CELL 分支）
        byte[] afterCells = cellWriter.write(base, List.of(
                DocxCellWriter.CellText.builder().t(0).r(1).c(1).text("B值").build()
        ));

        // 第 2 步：底稿里的 ${a} 仍要渲染（模拟 LayoutService 的占位符补渲染）
        byte[] out = RenderService.renderToBytes(
                new ByteArrayInputStream(afterCells), Map.of("a", "A值"));

        String text = extractText(out);
        assertThat(text).contains("A值").contains("B值");
        // 标签本身不能被写坏，占位符也不能留残余
        assertThat(text).contains("标签A").contains("标签B");
        assertThat(text).doesNotContain("${a}");
    }

    @Test
    void 正式生成时未识别字段不留占位符且不覆盖已填内容() throws Exception {
        byte[] afterCells = cellWriter.write(baseTemplate(), List.of(
                DocxCellWriter.CellText.builder().t(0).r(1).c(1).text("B值").build()
        ));

        // values 里没有 a：成品里不能出现 ${a}，也不能把单元格写成空白
        byte[] out = RenderService.renderToBytes(
                new ByteArrayInputStream(afterCells), Map.of());

        String text = extractText(out);
        assertThat(text).contains("B值").contains("标签A");
        assertThat(text).doesNotContain("${a}");
    }

    /** 3 行 2 列：第 0 行放一个占位符，第 1 行留给单元格绑定 */
    private byte[] baseTemplate() throws Exception {
        try (XWPFDocument doc = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            XWPFTable table = doc.createTable(3, 2);
            setText(table.getRow(0), 0, "标签A");
            setText(table.getRow(0), 1, "${a}");
            setText(table.getRow(1), 0, "标签B");
            setText(table.getRow(1), 1, "待填");
            doc.write(out);
            return out.toByteArray();
        }
    }

    private void setText(XWPFTableRow row, int col, String text) {
        XWPFTableCell cell = row.getCell(col);
        cell.removeParagraph(0);
        cell.addParagraph().createRun().setText(text);
    }

    private String extractText(byte[] docx) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(docx))) {
            for (XWPFTable table : doc.getTables()) {
                for (XWPFTableRow row : table.getRows()) {
                    row.getTableCells().forEach(c -> sb.append(c.getText()).append('|'));
                }
            }
        }
        return sb.toString();
    }
}
