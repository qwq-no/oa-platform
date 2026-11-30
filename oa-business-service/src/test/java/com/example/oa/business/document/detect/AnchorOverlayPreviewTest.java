package com.example.oa.business.document.detect;

import com.example.oa.business.document.entity.DocLayoutField;
import com.example.oa.business.document.service.PdfConvertService;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 把识别出的锚点矩形真的画到 PDF 上，导成 PNG 用眼睛看对不对得准。
 * <p>
 * 这个不是断言测试，是"人眼校验工具"：产物在 target/anchor-overlay.png。
 */
class AnchorOverlayPreviewTest {

    private static final Path TEMPLATE =
            Paths.get("..", "test", "fixtures", "blank-templates", "订舱托书模板.docx");

    @Test
    void 画出锚点框便于人眼核对() throws Exception {
        assumeTrue(Files.exists(TEMPLATE), "模板文件不存在，跳过");
        byte[] docx = Files.readAllBytes(TEMPLATE);

        // 1) 扫描出锚点标签
        var candidates = new BlankAnchorScanner().scan(new java.io.ByteArrayInputStream(docx));
        List<DocLayoutField> fields = new ArrayList<>();
        for (var c : candidates) {
            if (c.label() == null || c.label().isBlank()) continue;
            DocLayoutField f = new DocLayoutField();
            f.setLabel(c.label());
            f.setCharStart(c.charStart());
            f.setCharLen(c.charLen());
            f.setT(c.tableIndex());
            f.setR(c.row());
            f.setC(c.col());
            fields.add(f);
        }

        // 2) 反查坐标
        PdfConvertService convert = new PdfConvertService();
        setField(convert, "gotenbergUrl", "http://localhost:3000");
        setField(convert, "timeoutSeconds", 60);
        AnchorGeoLocator locator = new AnchorGeoLocator(convert);
        int located = locator.locate(docx, fields, "托书");
        assumeTrue(located > 0, "Gotenberg 不可用，跳过");

        // 3) 把框画到 PDF 上（红框 + 序号）
        byte[] pdf = convert.docxToPdf(docx, "托书.docx");
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            PDPage page = doc.getPage(0);
            PDRectangle box = page.getMediaBox();
            float w = box.getWidth();
            float h = box.getHeight();
            try (PDPageContentStream cs = new PDPageContentStream(doc, page,
                    PDPageContentStream.AppendMode.APPEND, true, true)) {
                int i = 1;
                for (DocLayoutField f : fields) {
                    if (f.getPosX() == null) continue;
                    float x = f.getPosX().floatValue() / 100f * w;
                    float top = f.getPosY().floatValue() / 100f * h;
                    float bw = f.getPosW().floatValue() / 100f * w;
                    float bh = f.getPosH().floatValue() / 100f * h;
                    float y = h - top - bh;

                    cs.setStrokingColor(Color.RED);
                    cs.setLineWidth(1f);
                    cs.addRect(x, y, bw, bh);
                    cs.stroke();

                    cs.beginText();
                    cs.setNonStrokingColor(Color.RED);
                    cs.setFont(new org.apache.pdfbox.pdmodel.font.PDType1Font(
                            org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName.HELVETICA_BOLD), 7);
                    cs.newLineAtOffset(x + 1, y + bh + 1);
                    cs.showText(String.valueOf(i));
                    cs.endText();
                    i++;
                }
            }
            BufferedImage img = new PDFRenderer(doc).renderImageWithDPI(0, 110, ImageType.RGB);
            Path out = Paths.get("target", "anchor-overlay.png");
            Files.createDirectories(out.getParent());
            ImageIO.write(img, "png", out.toFile());
            System.out.println("OVERLAY " + out.toAbsolutePath());
            for (DocLayoutField f : fields) {
                System.out.println("  " + f.getLabel() + " -> x=" + f.getPosX() + " y=" + f.getPosY()
                        + " w=" + f.getPosW() + " h=" + f.getPosH());
            }
        }
    }

    private void setField(Object target, String name, Object value) throws Exception {
        var field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
}
