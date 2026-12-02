package com.example.oa.business.document.service;

import com.example.oa.business.document.detect.BlankAnchorScanner;
import com.example.oa.business.document.entity.DocExtractTask;
import com.example.oa.business.document.entity.DocFile;
import com.example.oa.business.document.entity.DocLayoutField;
import com.example.oa.business.document.entity.DocTemplate;
import com.example.oa.business.document.extract.DocGridParser;
import com.example.oa.business.document.mapper.DocExtractTaskMapper;
import com.example.oa.business.document.mapper.DocLayoutFieldMapper;
import com.example.oa.business.document.render.DocxBoxWriter;
import com.example.oa.business.document.render.DocxCellWriter;
import com.example.oa.business.document.render.DocxTextWriter;
import com.example.oa.business.document.render.PdfLayoutRenderer;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 文本锚点全链路：扫描出的位置 → 存成绑定 → 生成时写回 docx。
 * <p>
 * 用真实的"订舱托书模板"，锚点在表格单元格里，走的是"整格文本改写"那条分支。
 */
class LayoutTextAnchorTest {

    private static final Path TEMPLATE =
            Paths.get("..", "test", "fixtures", "blank-templates", "订舱托书模板.docx");

    @Test
    void 单元格里的冒号锚点能把值写回模板() throws Exception {
        byte[] templateBytes = Files.readAllBytes(TEMPLATE);

        // 1) 扫描：找到"委托编号"这个锚点，确认它确实落在单元格里
        BlankAnchorScanner.Candidate anchor = new BlankAnchorScanner().scan(new ByteArrayInputStream(templateBytes))
                .stream()
                .filter(c -> c.label() != null && c.label().contains("委托编号"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("模板里没扫到 委托编号"));
        assertThat(anchor.tableIndex()).isGreaterThanOrEqualTo(0);

        DocLayoutField field = new DocLayoutField();
        field.setFieldKey("bookingNo");
        field.setLabel(anchor.label());
        field.setBindType(DocLayoutField.BIND_TEXT);
        field.setT(anchor.tableIndex());
        field.setR(anchor.row());
        field.setC(anchor.col());
        field.setCharStart(anchor.charStart());
        field.setCharLen(anchor.charLen());
        field.setContentTemplate("${bookingNo}");
        field.setFontSize(java.math.BigDecimal.valueOf(10));
        field.setBold(0);
        field.setAlign("LEFT");
        field.setColor("#000000");
        field.setPage(1);

        byte[] generated = render(templateBytes, field, Map.of("bookingNo", "HT-2026-0001"));

        String text = allText(generated);
        assertThat(text).contains("委托编号：HT-2026-0001");
    }

    private byte[] render(byte[] templateBytes, DocLayoutField field, Map<String, String> values) throws Exception {
        Path temp = Files.createTempFile("tpl-", ".docx");
        Files.write(temp, templateBytes);
        try {
            DocLayoutFieldMapper layoutMapper = mock(DocLayoutFieldMapper.class);
            DocExtractTaskMapper taskMapper = mock(DocExtractTaskMapper.class);
            TemplateService templateService = mock(TemplateService.class);
            ExtractService extractService = mock(ExtractService.class);
            FileStorageService fileStorage = mock(FileStorageService.class);
            PdfConvertService pdfConvert = mock(PdfConvertService.class);

            LayoutService service = new LayoutService(layoutMapper, taskMapper, templateService, extractService,
                    fileStorage, new DocxCellWriter(), new DocxTextWriter(), new DocGridParser(), new DocxBoxWriter(), new PdfLayoutRenderer(null), pdfConvert, new RenderService(taskMapper, templateService,
                    extractService, fileStorage, pdfConvert));

            DocExtractTask task = new DocExtractTask();
            task.setId(7L);
            task.setTemplateId(3L);
            task.setStatus(DocExtractTask.SUCCESS);
            when(taskMapper.selectById(anyLong())).thenReturn(task);

            DocTemplate template = new DocTemplate();
            template.setId(3L);
            template.setName("托书");
            template.setDocxFileId(11L);
            when(templateService.require(anyLong())).thenReturn(template);
            when(templateService.fieldKeysOf(any())).thenReturn(List.of());

            DocFile templateFile = new DocFile();
            templateFile.setId(11L);
            when(fileStorage.require(anyLong())).thenReturn(templateFile);
            when(fileStorage.pathOf(any())).thenReturn(temp);

            when(layoutMapper.selectList(any())).thenReturn(List.of(field));
            when(extractService.valuesOf(anyLong())).thenReturn(values);
            when(pdfConvert.docxToPdf(any(), anyString())).thenThrow(new IllegalStateException("不该转 PDF"));

            ArgumentCaptor<byte[]> captor = ArgumentCaptor.forClass(byte[].class);
            when(fileStorage.store(captor.capture(), anyString(), anyString(), anyString()))
                    .thenReturn(new DocFile());

            service.render(7L, "docx");
            return captor.getValue();
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private String allText(byte[] docx) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(docx))) {
            doc.getParagraphs().forEach(p -> sb.append(p.getText()).append('\n'));
            for (XWPFTable table : doc.getTables()) {
                for (XWPFTableRow row : table.getRows()) {
                    row.getTableCells().forEach(c -> sb.append(c.getText()).append('|'));
                }
            }
        }
        return sb.toString();
    }
}
