package com.example.oa.business.document.detect;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * 表格几何探针：拿真实 PDF 语料跑一遍，看"能提取出多少个单元格"。
 * 输出 target/table-grid-report.txt（UTF-8），供人眼判断。
 */
class TableGridProbeTest {

    private static final Path[] CORPUS = {
            Paths.get("C:", "Users", "wang", "Desktop", "模板文件"),
            Paths.get("C:", "Users", "wang", "Desktop", "attachments"),
    };

    private final PdfTableGridExtractor extractor = new PdfTableGridExtractor();

    @Test
    void 统计语料里的表格识别情况() throws Exception {
        List<String> lines = new ArrayList<>();
        int files = 0;
        int withCells = 0;
        int totalCells = 0;

        for (Path dir : CORPUS) {
            if (!Files.isDirectory(dir)) {
                lines.add("[跳过] 目录不存在: " + dir);
                continue;
            }
            List<Path> pdfs;
            try (Stream<Path> s = Files.walk(dir)) {
                pdfs = s.filter(p -> p.toString().toLowerCase().endsWith(".pdf")).sorted().toList();
            }
            for (Path pdf : pdfs) {
                files++;
                try {
                    var pages = extractor.analyzeFile(pdf);
                    int cells = 0;
                    int texts = 0;
                    int inCells = 0;
                    int h = 0;
                    int v = 0;
                    for (var pg : pages) {
                        cells += pg.cells().size();
                        texts += pg.textBlocks();
                        inCells += pg.textInCells();
                        h += pg.horizontalLines();
                        v += pg.verticalLines();
                    }
                    totalCells += cells;
                    if (cells > 0) {
                        withCells++;
                    }
                    String name = pdf.getFileName().toString();
                    if (name.length() > 40) {
                        name = name.substring(0, 40) + "…";
                    }
                    lines.add(String.format("%-42s 页=%d 横线=%d 竖线=%d 单元格=%d 文字=%d 在格内=%d",
                            name, pages.size(), h, v, cells, texts, inCells));
                } catch (Exception e) {
                    lines.add(String.format("%-42s 解析失败: %s", pdf.getFileName(), e.getMessage()));
                }
            }
        }

        String summary = String.format("==== 合计：%d 个 PDF，%d 个能提出表格单元格，单元格总数 %d",
                files, withCells, totalCells);
        lines.add(summary);
        System.out.println(summary);

        Path out = Paths.get("target", "table-grid-report.txt");
        Files.createDirectories(out.getParent());
        Files.write(out, lines);
    }

    /** 生产链路是 docx→PDF，Word 表格转出来应该有矢量线；单独验一下 */
    @Test
    void 用docx转出来的PDF验证表格线() throws Exception {
        var convert = new com.example.oa.business.document.service.PdfConvertService();
        var f1 = convert.getClass().getDeclaredField("gotenbergUrl");
        f1.setAccessible(true);
        f1.set(convert, "http://localhost:3000");
        var f2 = convert.getClass().getDeclaredField("timeoutSeconds");
        f2.setAccessible(true);
        f2.set(convert, 60);

        List<Path> docx = new ArrayList<>();
        for (String d : new String[]{"..\\test\\fixtures", "..\\test\\fixtures\\blank-templates"}) {
            Path dir = Paths.get(d);
            if (!Files.isDirectory(dir)) continue;
            try (Stream<Path> s = Files.list(dir)) {
                docx.addAll(s.filter(p -> p.toString().toLowerCase().endsWith(".docx")).toList());
            }
        }

        List<String> lines = new ArrayList<>();
        for (Path d : docx) {
            try {
                byte[] pdf = convert.docxToPdf(Files.readAllBytes(d), d.getFileName() + ".pdf");
                try (var doc = org.apache.pdfbox.Loader.loadPDF(pdf)) {
                    var pages = extractor.analyze(doc);
                    int h = 0, v = 0, cells = 0, texts = 0, inCells = 0;
                    for (var pg : pages) {
                        h += pg.horizontalLines(); v += pg.verticalLines();
                        cells += pg.cells().size(); texts += pg.textBlocks(); inCells += pg.textInCells();
                    }
                    lines.add(String.format("%-32s 页=%d 横线=%d 竖线=%d 单元格=%d 文字=%d 在格内=%d",
                            d.getFileName(), pages.size(), h, v, cells, texts, inCells));
                }
            } catch (Exception e) {
                lines.add(String.format("%-32s 失败: %s", d.getFileName(), e.getMessage()));
            }
        }
        lines.forEach(System.out::println);
        Files.write(Paths.get("target", "table-grid-docx.txt"), lines);
    }
}
