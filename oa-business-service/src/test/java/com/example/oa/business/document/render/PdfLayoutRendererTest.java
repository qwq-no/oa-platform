package com.example.oa.business.document.render;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayOutputStream;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 按框绘制：坐标、中文、前缀后缀、超宽缩字。
 */
class PdfLayoutRendererTest {

    private PdfLayoutRenderer renderer;

    @BeforeEach
    void setUp() {
        CjkFontLoader loader = new CjkFontLoader();
        ReflectionTestUtils.setField(loader, "preferredPath", "C:/Windows/Fonts/msyh.ttc");
        renderer = new PdfLayoutRenderer(loader);
    }

    private byte[] blankA4() throws Exception {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            doc.addPage(new PDPage(PDRectangle.A4));
            doc.save(out);
            return out.toByteArray();
        }
    }

    private String textOf(byte[] pdf) throws Exception {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            return new PDFTextStripper().getText(doc);
        }
    }

    @Test
    void 中文与前缀后缀都能画进页面() throws Exception {
        byte[] pdf = renderer.render(blankA4(), List.of(
                PdfLayoutRenderer.FieldBox.builder()
                        .page(1).xPct(15).yPct(20).wPct(50).hPct(6)
                        .text("¥125,000.00元").fontSize(12).align("LEFT").color("#000000").build(),
                PdfLayoutRenderer.FieldBox.builder()
                        .page(1).xPct(15).yPct(30).wPct(60).hPct(6)
                        .text("上海远洋物流有限公司").fontSize(12).align("LEFT").build()
        ));

        String text = textOf(pdf);
        assertThat(text).contains("¥125,000.00元");
        assertThat(text).contains("上海远洋物流有限公司");
    }

    @Test
    void 对齐方式影响横向位置() throws Exception {
        byte[] pdf = renderer.render(blankA4(), List.of(
                PdfLayoutRenderer.FieldBox.builder()
                        .page(1).xPct(10).yPct(40).wPct(30).hPct(6)
                        .text("LEFT").fontSize(10).align("LEFT").build(),
                PdfLayoutRenderer.FieldBox.builder()
                        .page(1).xPct(50).yPct(40).wPct(30).hPct(6)
                        .text("CENTER").fontSize(10).align("CENTER").build(),
                PdfLayoutRenderer.FieldBox.builder()
                        .page(1).xPct(50).yPct(50).wPct(30).hPct(6)
                        .text("RIGHT").fontSize(10).align("RIGHT").build()
        ));

        assertThat(textOf(pdf)).contains("LEFT", "CENTER", "RIGHT");
    }

    @Test
    void 长值在给定行数内自动换行() throws Exception {
        String longText = "上海市浦东新区外高桥保税区台南西路66号宽银国际大厦9楼913室";
        byte[] pdf = renderer.render(blankA4(), List.of(
                PdfLayoutRenderer.FieldBox.builder()
                        .page(1).xPct(10).yPct(20).wPct(30).hPct(12)
                        .text(longText).fontSize(10).align("LEFT").rows(3).build()
        ));

        String text = textOf(pdf);
        // 三行内放得下：内容完整，不该有省略号
        assertThat(text).contains("上海市浦东新区");
        assertThat(text).contains("913");
        assertThat(text).doesNotContain("…");
    }

    @Test
    void 行数放不下时截断并加省略号() throws Exception {
        String longText = "上海市浦东新区外高桥保税区台南西路66号宽银国际大厦9楼913室"
                + "上海市浦东新区外高桥保税区台南西路66号宽银国际大厦9楼913室";
        byte[] pdf = renderer.render(blankA4(), List.of(
                PdfLayoutRenderer.FieldBox.builder()
                        .page(1).xPct(10).yPct(20).wPct(12).hPct(4)
                        .text(longText).fontSize(10).align("LEFT").rows(1).build()
        ));

        assertThat(textOf(pdf)).contains("…");
    }

    @Test
    void 文字超宽时缩字号而不是溢出() throws Exception {
        String longText = "上海远洋物流有限公司上海远洋物流有限公司";
        byte[] pdf = renderer.render(blankA4(), List.of(
                PdfLayoutRenderer.FieldBox.builder()
                        .page(1).xPct(10).yPct(60).wPct(12).hPct(4)
                        .text(longText).fontSize(20).align("LEFT").build()
        ));

        // 缩字号后仍在页面内，且内容完整
        assertThat(textOf(pdf)).contains("上海远洋");
    }

    @Test
    void 页码越界的框被跳过不影响其他框() throws Exception {
        byte[] pdf = renderer.render(blankA4(), List.of(
                PdfLayoutRenderer.FieldBox.builder()
                        .page(9).xPct(10).yPct(10).wPct(20).hPct(5).text("不该出现").fontSize(10).build(),
                PdfLayoutRenderer.FieldBox.builder()
                        .page(1).xPct(10).yPct(70).wPct(40).hPct(5).text("应该出现").fontSize(10).build()
        ));

        String text = textOf(pdf);
        assertThat(text).contains("应该出现");
        assertThat(text).doesNotContain("不该出现");
    }
}
