package com.example.oa.business.document.detect;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 可行性探针：标签在纸面上的坐标能不能从 PDF 里反查出来。
 * <p>
 * 这是"预览上画红线"的前置条件——docx 里只有段落/字符位置，没有纸面坐标；
 * 把底稿转一次 PDF，再用文本 + 字形位置找回坐标，是唯一不引入占位符的路子。
 * <p>
 * 依赖本地 Gotenberg（localhost:3000），没起时自动跳过。
 */
class AnchorCoordinateProbeTest {

    private static final String GOTENBERG = "http://localhost:3000/forms/libreoffice/convert";
    private static final Path TEMPLATE =
            Paths.get("..", "test", "fixtures", "blank-templates", "订舱托书模板.docx");

    @Test
    void 订舱托书模板的标签坐标可以从PDF反查() throws Exception {
        assumeTrue(Files.exists(TEMPLATE), "模板文件不存在，跳过");
        byte[] docx = Files.readAllBytes(TEMPLATE);

        byte[] pdf;
        try {
            pdf = convert(docx, TEMPLATE.getFileName().toString());
        } catch (Exception e) {
            assumeTrue(false, "Gotenberg 不可用，跳过: " + e.getMessage());
            return;
        }

        List<String> lines = new ArrayList<>();
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            lines.add("页数=" + doc.getNumberOfPages() + "  PDF 大小=" + pdf.length + " 字节");
            for (int page = 0; page < doc.getNumberOfPages(); page++) {
                PDRectangle box = doc.getPage(page).getMediaBox();
                lines.add("--- 第 " + (page + 1) + " 页  宽=" + box.getWidth() + " 高=" + box.getHeight());
                lines.addAll(locate(doc, page, "委托编号"));
                lines.addAll(locate(doc, page, "电话"));
                lines.addAll(locate(doc, page, "订舱备注"));
                lines.addAll(locate(doc, page, "Shipper"));
            }
        }

        Path out = Paths.get("target", "anchor-coords.txt");
        Files.createDirectories(out.getParent());
        Files.write(out, lines);
        System.out.println(String.join("\n", lines));
    }

    /** 在一页里找某个标签，打印首字的位置与"往右延伸一段"的矩形 */
    private List<String> locate(PDDocument doc, int pageIndex, String label) throws IOException {
        List<String> out = new ArrayList<>();
        PDFTextStripper stripper = new PDFTextStripper() {
            @Override
            protected void writeString(String text, List<TextPosition> positions) {
                // 逐片段拼接：Word 常把一句话拆成多个 text 片段
                StringBuilder sb = new StringBuilder();
                for (TextPosition tp : positions) {
                    sb.append(tp.getUnicode());
                }
                int at = sb.indexOf(label);
                if (at >= 0 && at + label.length() <= positions.size()) {
                    TextPosition first = positions.get(at);
                    TextPosition last = positions.get(at + label.length() - 1);
                    float x = first.getXDirAdj();
                    float y = last.getYDirAdj();
                    float w = last.getXDirAdj() + last.getWidthDirAdj() - x;
                    float h = Math.max(first.getHeightDir(), last.getHeightDir());
                    out.add(String.format("  [%s] x=%.1f y=%.1f w=%.1f h=%.1f  片段=%s",
                            label, x, y, w, h, sb));
                }
            }
        };
        stripper.setSortByPosition(true);
        stripper.setStartPage(pageIndex + 1);
        stripper.setEndPage(pageIndex + 1);
        stripper.getText(doc);
        if (out.isEmpty()) {
            out.add("  [" + label + "] 未找到");
        }
        return out;
    }

    /** 最小化 multipart 上传，避免为了一个探针引入额外 HTTP 客户端 */
    private byte[] convert(byte[] docx, String fileName) throws Exception {
        String boundary = "----oa" + System.nanoTime();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
        body.write(("Content-Disposition: form-data; name=\"files\"; filename=\"" + fileName + "\"\r\n")
                .getBytes(StandardCharsets.UTF_8));
        body.write("Content-Type: application/vnd.openxmlformats-officedocument.wordprocessingml.document\r\n\r\n"
                .getBytes(StandardCharsets.UTF_8));
        body.write(docx);
        body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));

        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        HttpRequest request = HttpRequest.newBuilder(URI.create(GOTENBERG))
                .timeout(Duration.ofSeconds(120))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
                .build();
        HttpResponse<byte[]> resp = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (resp.statusCode() != 200) {
            throw new IllegalStateException("Gotenberg 返回 " + resp.statusCode());
        }
        return resp.body();
    }
}
