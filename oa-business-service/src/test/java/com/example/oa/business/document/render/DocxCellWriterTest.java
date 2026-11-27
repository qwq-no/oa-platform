package com.example.oa.business.document.render;

import com.example.oa.business.document.extract.DocGridParser;
import com.example.oa.business.document.extract.model.GridTable;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 按逻辑坐标写回 docx：普通单元格、合并单元格、样式。
 */
class DocxCellWriterTest {

    private final DocxCellWriter writer = new DocxCellWriter();
    private final DocGridParser parser = new DocGridParser();

    private byte[] fixture(String name) throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/documents/" + name)) {
            assertThat(in).isNotNull();
            return in.readAllBytes();
        }
    }

    @Test
    void 写入普通单元格后再解析能读到新值() throws Exception {
        byte[] out = writer.write(fixture("sample-contract.docx"), List.of(
                DocxCellWriter.CellText.builder().t(0).r(0).c(1).text("HT-9999").build(),
                DocxCellWriter.CellText.builder().t(0).r(9).c(1).text("¥125,000.00元").build()
        ));

        List<GridTable> tables = parser.parse(new ByteArrayInputStream(out));
        GridTable table = tables.get(0);
        assertThat(table.at(0, 1).getText()).isEqualTo("HT-9999");
        assertThat(table.at(9, 1).getText()).isEqualTo("¥125,000.00元");
        // 其他单元格不受影响
        assertThat(table.at(0, 0).getText()).isEqualTo("合同编号");
    }

    @Test
    void 写入纵向合并的逻辑单元格会落到主单元格() throws Exception {
        byte[] out = writer.write(fixture("sample-merged.docx"), List.of(
                DocxCellWriter.CellText.builder().t(0).r(2).c(0).text("收货信息-改").build()
        ));

        GridTable table = parser.parse(new ByteArrayInputStream(out)).get(0);
        assertThat(table.at(2, 0).getText()).isEqualTo("收货信息-改");
        // 续行依旧归属主单元格
        assertThat(table.covering(3, 0).getText()).isEqualTo("收货信息-改");
        assertThat(table.at(2, 0).getRowSpan()).isEqualTo(2);
    }

    @Test
    void 样式写入字号与加粗() throws Exception {
        byte[] out = writer.write(fixture("sample-contract.docx"), List.of(
                DocxCellWriter.CellText.builder()
                        .t(0).r(1).c(1).text("上海远洋物流有限公司")
                        .fontSize(14f).bold(true).color("#FF0000").align("CENTER").build()
        ));

        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(out))) {
            XWPFTable table = doc.getTables().get(0);
            var run = table.getRow(1).getCell(1).getParagraphs().get(0).getRuns().get(0);
            assertThat(run.getFontSizeAsDouble()).isEqualTo(14.0);
            assertThat(run.isBold()).isTrue();
            assertThat(run.getColor()).isEqualTo("FF0000");
        }
    }

    @Test
    void 越界坐标被跳过不影响其他写入() throws Exception {
        byte[] out = writer.write(fixture("sample-contract.docx"), List.of(
                DocxCellWriter.CellText.builder().t(9).r(0).c(0).text("不该出现").build(),
                DocxCellWriter.CellText.builder().t(0).r(0).c(0).text("合同编号（改）").build()
        ));

        GridTable table = parser.parse(new ByteArrayInputStream(out)).get(0);
        assertThat(table.at(0, 0).getText()).isEqualTo("合同编号（改）");
    }
}
