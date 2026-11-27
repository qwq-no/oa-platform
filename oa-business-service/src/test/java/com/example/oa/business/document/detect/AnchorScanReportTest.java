package com.example.oa.business.document.detect;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 空白锚点扫描的度量报告：看规则能捞到多少、标签能不能读出来。
 * <p>
 * 不是断言"识别率必须 100%"，而是把数字打印出来供人工判断漏检/误判。
 * 外部语料放在 {@code test/fixtures/external*}，已 gitignore，缺失时自动跳过。
 */
class AnchorScanReportTest {

    private static final Path EXTERNAL_EN = Paths.get("..", "test", "fixtures", "external");
    private static final Path EXTERNAL_ZH = Paths.get("..", "test", "fixtures", "external-zh");
    /** 真正的"待填空模板"放这里——漏检率只能靠这类文件才测得出来 */
    private static final Path BLANK_TEMPLATES = Paths.get("..", "test", "fixtures", "blank-templates");

    private final BlankAnchorScanner scanner = new BlankAnchorScanner();

    @Test
    void 扫描样本与外部语料并打印度量() throws Exception {
        List<String> lines = new ArrayList<>();
        int totalCandidates = 0;
        int totalLabeled = 0;

        // 1) 自带夹具
        for (String name : List.of("sample-contract.docx", "sample-merged.docx", "sample-template.docx",
                "sample-booking-en.docx", "sample-paragraph-form.docx")) {
            try (InputStream in = getClass().getResourceAsStream("/documents/" + name)) {
                if (in == null) {
                    continue;
                }
                List<BlankAnchorScanner.Candidate> cs = scanner.scan(in);
                long labeled = cs.stream().filter(BlankAnchorScanner.Candidate::hasLabel).count();
                totalCandidates += cs.size();
                totalLabeled += labeled;
                lines.add(summary("夹具", name, cs.size(), labeled, cs));
            }
        }

        // 2) 外部语料
        for (Path dir : List.of(BLANK_TEMPLATES, EXTERNAL_EN, EXTERNAL_ZH)) {
            for (Path file : docxFiles(dir)) {
                try (InputStream in = Files.newInputStream(file)) {
                    List<BlankAnchorScanner.Candidate> cs = scanner.scan(in);
                    long labeled = cs.stream().filter(BlankAnchorScanner.Candidate::hasLabel).count();
                    totalCandidates += cs.size();
                    totalLabeled += labeled;
                    if (cs.isEmpty()) {
                        // 零候选要看是"单子已填满"还是"扫描器结构上看不到"
                        lines.add(String.format("[%s] %s  候选=0  %s",
                                dir.getFileName(), file.getFileName(), structureOf(file)));
                    } else {
                        lines.add(summary(dir.getFileName().toString(), file.getFileName().toString(),
                                cs.size(), labeled, cs));
                    }
                }
            }
        }

        lines.forEach(System.out::println);
        String tail = "==== 合计：候选 " + totalCandidates + " 条，能读出标签 " + totalLabeled
                + " 条（" + pct(totalLabeled, totalCandidates) + "）";
        System.out.println(tail);

        // 控制台是 GBK，中文会乱码；同时写一份 UTF-8 报告便于直接看
        Path report = Paths.get("target", "anchor-report.txt");
        Files.createDirectories(report.getParent());
        List<String> all = new ArrayList<>(lines);
        all.add(tail);
        Files.write(report, all);

        assertThat(totalCandidates).isPositive();
    }

    private String summary(String group, String name, int count, long labeled,
                           List<BlankAnchorScanner.Candidate> cs) {
        Map<String, Long> byRule = new LinkedHashMap<>();
        cs.forEach(c -> byRule.merge(c.rule(), 1L, Long::sum));
        StringBuilder sb = new StringBuilder();
        sb.append(String.format("[%s] %s  候选=%d 有标签=%d (%.0f%%) 分布=%s",
                group, name, count, labeled, count == 0 ? 0 : labeled * 100.0 / count, byRule));
        // 前 6 条明细，便于人眼看有没有误判
        cs.stream().limit(6).forEach(c -> sb.append("\n      ").append(c));
        return sb.toString();
    }

    private String pct(long a, long b) {
        return b == 0 ? "-" : String.format("%.1f%%", a * 100.0 / b);
    }

    /** 零候选文件的结构画像：段落/表格数量、含冒号（像"标签：值"）的段落数 */
    private String structureOf(Path file) {
        int paragraphs = 0;
        int tables = 0;
        int labelish = 0;
        try (InputStream in = Files.newInputStream(file);
             org.apache.poi.xwpf.usermodel.XWPFDocument doc =
                     new org.apache.poi.xwpf.usermodel.XWPFDocument(in)) {
            for (org.apache.poi.xwpf.usermodel.IBodyElement el : doc.getBodyElements()) {
                if (el instanceof org.apache.poi.xwpf.usermodel.XWPFParagraph p) {
                    paragraphs++;
                    if (p.getText() != null && (p.getText().contains("：") || p.getText().contains(":"))) {
                        labelish++;
                    }
                } else if (el instanceof org.apache.poi.xwpf.usermodel.XWPFTable) {
                    tables++;
                }
            }
        } catch (Exception e) {
            return "读取失败: " + e.getMessage();
        }
        return "段落=" + paragraphs + " 表格=" + tables + " 含冒号段落=" + labelish;
    }

    private List<Path> docxFiles(Path dir) {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> stream = Files.list(dir)) {
            return stream.filter(p -> p.toString().toLowerCase().endsWith(".docx"))
                    .sorted()
                    .toList();
        } catch (Exception e) {
            return List.of();
        }
    }
}
