package com.example.oa.business.document.detect;

import com.example.oa.business.document.support.GotenbergProbe;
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
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 把识别出的单元格画回 PDF 上，导成 PNG，用眼睛核对是否贴合表格线。
 * 产物：target/cell-overlay.png
 */
class CellOverlayTest {

    private static final Path TEMPLATE =
            Paths.get("..", "docs", "templates", "订舱托书模板.docx");

    @Test
    void 画出单元格便于核对() throws Exception {
        assumeTrue(Files.exists(TEMPLATE), "模板不存在，跳过");
        GotenbergProbe.assumeAvailable();
        byte[] pdf = convert(Files.readAllBytes(TEMPLATE), TEMPLATE.getFileName().toString());

        try (PDDocument doc = Loader.loadPDF(pdf)) {
            var pages = new PdfTableGridExtractor().analyze(doc);
            var page = pages.get(0);
            PDPage target = doc.getPage(0);
            PDRectangle box = target.getMediaBox();
            float ph = box.getHeight();

            try (PDPageContentStream cs = new PDPageContentStream(doc, target,
                    PDPageContentStream.AppendMode.APPEND, true, true)) {
                cs.setStrokingColor(new Color(0, 120, 255));
                cs.setLineWidth(0.6f);
                for (var c : page.cells()) {
                    // 单元格坐标是"顶部原点"，PDF 画图要换成左下原点
                    float y = ph - c.y() - c.h();
                    cs.addRect(c.x(), y, c.w(), c.h());
                }
                cs.stroke();
            }

            var img = new PDFRenderer(doc).renderImageWithDPI(0, 130, ImageType.RGB);
            Path out = Paths.get("target", "cell-overlay.png");
            Files.createDirectories(out.getParent());
            ImageIO.write(img, "png", out.toFile());
            System.out.println("OVERLAY " + out.toAbsolutePath() + " 单元格=" + page.cells().size());
        }
    }

    private byte[] convert(byte[] file, String name) throws Exception {
        Path tmp = Files.createTempFile("tpl-", ".docx");
        Files.write(tmp, file);
        String boundary = "----cell" + System.nanoTime();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
        body.write(("Content-Disposition: form-data; name=\"files\"; filename=\"" + name + "\"\r\n")
                .getBytes(StandardCharsets.UTF_8));
        body.write("Content-Type: application/octet-stream\r\n\r\n".getBytes(StandardCharsets.UTF_8));
        body.write(file);
        body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));

        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        String base = GotenbergProbe.url();
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        HttpRequest req = HttpRequest.newBuilder(URI.create(base + "/forms/libreoffice/convert"))
                .timeout(Duration.ofSeconds(120))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
                .build();
        HttpResponse<byte[]> resp = client.send(req, HttpResponse.BodyHandlers.ofByteArray());
        if (resp.statusCode() != 200) {
            throw new IllegalStateException("Gotenberg " + resp.statusCode());
        }
        return resp.body();
    }
}
