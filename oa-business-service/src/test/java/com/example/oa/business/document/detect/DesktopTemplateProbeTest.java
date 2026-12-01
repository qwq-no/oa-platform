package com.example.oa.business.document.detect;

import org.junit.jupiter.api.Test;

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
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * 桌面模板体检：把 .doc/.docx/.xls/.xlsx 统一转成 PDF，再看表格几何能不能提出来。
 * <p>
 * 输出 target/desktop-templates.txt，用于判断"这份模板适不适合当底稿"。
 */
class DesktopTemplateProbeTest {

    // 语料已收进工作区：docs/templates（不再依赖桌面目录）
    private static final Path DIR = Paths.get("..", "docs", "templates");
    private static final String GOTENBERG = "http://localhost:3000/forms/libreoffice/convert";

    private final PdfTableGridExtractor extractor = new PdfTableGridExtractor();

    @Test
    void 桌面模板逐个体检() throws Exception {
        if (!Files.isDirectory(DIR)) {
            System.out.println("目录不存在，跳过: " + DIR);
            return;
        }
        List<Path> files;
        try (Stream<Path> s = Files.list(DIR)) {
            files = s.filter(this::isOfficeFile).sorted().toList();
        }

        List<String> lines = new ArrayList<>();
        int convertFail = 0;
        int noLines = 0;
        int ok = 0;

        for (Path f : files) {
            String name = f.getFileName().toString();
            String ext = ext(name);
            try {
                byte[] pdf = convert(f);
                try (var doc = org.apache.pdfbox.Loader.loadPDF(pdf)) {
                    var pages = extractor.analyze(doc);
                    int h = 0;
                    int v = 0;
                    int cells = 0;
                    int texts = 0;
                    int inCells = 0;
                    for (var pg : pages) {
                        h += pg.horizontalLines();
                        v += pg.verticalLines();
                        cells += pg.cells().size();
                        texts += pg.textBlocks();
                        inCells += pg.textInCells();
                    }
                    if (h + v == 0) {
                        noLines++;
                    } else if (cells > 0) {
                        ok++;
                    }
                    String verdict = h + v == 0 ? "无表格线(纯文字排版)"
                            : cells == 0 ? "有线但没围出格子"
                            : "可用";
                    lines.add(String.format("%-34s %-6s 页=%d 横线=%3d 竖线=%3d 格=%3d 文字=%4d 格内=%4d  %s",
                            shorten(name), ext, pages.size(), h, v, cells, texts, inCells, verdict));
                }
            } catch (Exception e) {
                convertFail++;
                lines.add(String.format("%-34s %-6s 转换失败: %s", shorten(name), ext, e.getMessage()));
            }
        }

        String summary = String.format("==== 共 %d 份：可用 %d，无表格线 %d，转换失败 %d",
                files.size(), ok, noLines, convertFail);
        lines.add(summary);
        System.out.println(summary);
        Files.createDirectories(Paths.get("target"));
        Files.write(Paths.get("target", "desktop-templates.txt"), lines);
    }

    private boolean isOfficeFile(Path p) {
        String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
        return n.endsWith(".docx") || n.endsWith(".doc")
                || n.endsWith(".xlsx") || n.endsWith(".xls");
    }

    private String ext(String name) {
        int i = name.lastIndexOf('.');
        return i < 0 ? "" : name.substring(i + 1).toLowerCase(Locale.ROOT);
    }

    private String shorten(String name) {
        String base = name.length() > 32 ? name.substring(0, 32) + "…" : name;
        return base;
    }

    /** 直接用 LibreOffice 转换（Gotenberg 不关心具体 office 子类型） */
    private byte[] convert(Path file) throws Exception {
        String boundary = "----probe" + System.nanoTime();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
        body.write(("Content-Disposition: form-data; name=\"files\"; filename=\""
                + file.getFileName() + "\"\r\n").getBytes(StandardCharsets.UTF_8));
        body.write("Content-Type: application/octet-stream\r\n\r\n".getBytes(StandardCharsets.UTF_8));
        body.write(Files.readAllBytes(file));
        body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));

        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        HttpRequest request = HttpRequest.newBuilder(URI.create(GOTENBERG))
                .timeout(Duration.ofSeconds(120))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
                .build();
        HttpResponse<byte[]> resp = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (resp.statusCode() != 200) {
            throw new IllegalStateException("Gotenberg " + resp.statusCode());
        }
        return resp.body();
    }
}
