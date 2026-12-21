package com.example.oa.business.document.detect;

import com.example.oa.business.document.entity.DocLayoutField;
import com.example.oa.business.document.service.PdfConvertService;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.apache.pdfbox.util.Matrix;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * B116 的字形几何测试：旋转文字要命中字形包围盒，最终守卫要丢弃压着预印文字的框。
 */
class AnchorGeoLocatorGlyphTest {

    @Test
    void 旋转九十度的文字按实际包围盒命中而不是旧坐标点() throws Exception {
        byte[] pdf = rotatedPdf();
        List<TextPosition> positions = positions(pdf);
        List<AnchorGeoLocator.GlyphBox> boxes = new ArrayList<>();
        for (TextPosition tp : positions) {
            if (tp.getUnicode() != null && !tp.getUnicode().isBlank()) {
                boxes.add(AnchorGeoLocator.glyphBox(tp));
            }
        }
        assertThat(boxes).isNotEmpty();
        float x1 = boxes.stream().map(AnchorGeoLocator.GlyphBox::x1).min(Float::compare).orElseThrow();
        float x2 = boxes.stream().map(AnchorGeoLocator.GlyphBox::x2).max(Float::compare).orElseThrow();
        float y1 = boxes.stream().map(AnchorGeoLocator.GlyphBox::y1).min(Float::compare).orElseThrow();
        float y2 = boxes.stream().map(AnchorGeoLocator.GlyphBox::y2).max(Float::compare).orElseThrow();

        // 在 (100,300) 处逆时针转 90°：页顶坐标中文字应在 x≈84..100、y≈60..100；
        // 旧的 getXDirAdj/getYDirAdj 中心点会跑到 (300,100) 附近，这就是漏判的来源。
        assertThat(x1).isBetween(75f, 95f);
        assertThat(x2).isBetween(95f, 105f);
        assertThat(y1).isBetween(45f, 70f);
        assertThat(y2).isBetween(95f, 105f);

        PdfTableGridExtractor.Cell cell = new PdfTableGridExtractor.Cell(
                x1 - 1, y1 - 1, x2 - x1 + 2, y2 - y1 + 2);
        assertThat(AnchorGeoLocator.isCellEmpty(cell, boxes)).isFalse();
    }

    @Test
    void 预印文字压框要丢弃但空白框与占位符框保留() throws Exception {
        PdfConvertService convert = mock(PdfConvertService.class);
        when(convert.docxToPdf(any(), anyString())).thenReturn(guardPdf());
        AnchorGeoLocator locator = new AnchorGeoLocator(convert);

        List<DocLayoutField> fields = List.of(
                field("压字", 90, 70, 80, 50),
                field("空白", 250, 70, 60, 50),
                field("占位符", 90, 170, 150, 50));
        List<DocLayoutField> kept = locator.dropFieldsCoveringText(new byte[0], fields, "t");

        assertThat(kept).extracting(DocLayoutField::getLabel)
                .containsExactly("空白", "占位符");
    }

    private DocLayoutField field(String label, float x, float y, float w, float h) {
        // 400x400 页面上的 pt 坐标 → 百分比
        DocLayoutField f = new DocLayoutField();
        f.setLabel(label);
        f.setPage(1);
        f.setPosX(BigDecimal.valueOf(x / 4.0));
        f.setPosY(BigDecimal.valueOf(y / 4.0));
        f.setPosW(BigDecimal.valueOf(w / 4.0));
        f.setPosH(BigDecimal.valueOf(h / 4.0));
        return f;
    }

    private byte[] rotatedPdf() throws IOException {
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage(new PDRectangle(400, 400));
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 16);
                cs.setTextMatrix(new Matrix(0, 1, -1, 0, 100, 300));
                cs.showText("VERT");
                cs.endText();
            }
            return bytes(doc);
        }
    }

    private byte[] guardPdf() throws IOException {
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage(new PDRectangle(400, 400));
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 16);
                cs.newLineAtOffset(100, 300);
                cs.showText("HELLO");
                cs.endText();

                cs.beginText();
                cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 16);
                cs.newLineAtOffset(100, 200);
                cs.showText("${name}");
                cs.endText();
            }
            return bytes(doc);
        }
    }

    private byte[] bytes(PDDocument doc) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        doc.save(out);
        return out.toByteArray();
    }

    private List<TextPosition> positions(byte[] pdf) throws IOException {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            List<TextPosition> collected = new ArrayList<>();
            PDFTextStripper stripper = new PDFTextStripper() {
                @Override
                protected void writeString(String text, List<TextPosition> positions) {
                    collected.addAll(positions);
                }
            };
            stripper.setSortByPosition(true);
            stripper.getText(doc);
            return collected;
        }
    }
}
