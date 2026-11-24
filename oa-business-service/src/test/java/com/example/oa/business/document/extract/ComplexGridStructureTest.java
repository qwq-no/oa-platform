package com.example.oa.business.document.extract;

import com.example.oa.business.document.extract.model.GridCell;
import com.example.oa.business.document.extract.model.GridTable;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 复杂真实文档的结构校验（中文采购/招标类，表格多、合并多）。
 * <p>
 * 这里不问"字段抽对没"，只问最基础的：网格归一化有没有错位、越界、重叠。
 * 样本不随仓库分发，目录不存在时跳过。
 */
class ComplexGridStructureTest {

    private static final Path CORPUS = Paths.get("..", "test", "fixtures", "external-zh");

    private final DocGridParser parser = new DocGridParser();

    @Test
    void 复杂表格的网格归一化不应越界或重叠() throws Exception {
        List<Path> files = docxFiles();
        if (files.isEmpty()) {
            return;
        }

        List<String> problems = new ArrayList<>();
        List<String> lines = new ArrayList<>();
        lines.add("| 文件 | 表格数 | 段落数 | 合并格 |");
        lines.add("|---|---|---|---|");
        for (Path file : files) {
            try (InputStream in = Files.newInputStream(file)) {
                DocModel model = parser.parseAll(in);
                assertThat(model.isEmpty()).as(file.getFileName() + " 既无表格也无段落").isFalse();

                int merged = 0;
                for (GridTable table : model.getTables()) {
                    int r = table.getRowCount();
                    int c = table.getColCount();
                    if (r == 0 || c == 0) {
                        problems.add(file.getFileName() + " 表" + table.getIndex() + " 尺寸为 0");
                        continue;
                    }

                    boolean[][] covered = new boolean[r][c];
                    for (GridCell cell : table.getCells()) {
                        if (cell.getCol() + cell.getSpan() > c) {
                            problems.add(String.format("%s 表%d 行%d 列%d span=%d 越界",
                                    file.getFileName(), table.getIndex(), cell.getRow(), cell.getCol(), cell.getSpan()));
                            continue;
                        }
                        if (cell.getRow() + cell.getRowSpan() > r) {
                            problems.add(String.format("%s 表%d 行%d rowSpan=%d 越界",
                                    file.getFileName(), table.getIndex(), cell.getRow(), cell.getRowSpan()));
                            continue;
                        }
                        if (cell.getSpan() > 1 || cell.getRowSpan() > 1) {
                            merged++;
                        }
                        for (int i = 0; i < cell.getRowSpan(); i++) {
                            for (int j = 0; j < cell.getSpan(); j++) {
                                int rr = cell.getRow() + i;
                                int cc = cell.getCol() + j;
                                if (covered[rr][cc]) {
                                    problems.add(String.format("%s 表%d (%d,%d) 被多个单元格覆盖",
                                            file.getFileName(), table.getIndex(), rr, cc));
                                }
                                covered[rr][cc] = true;
                            }
                        }
                    }
                }

                System.out.printf("%-56s 表=%d 段落=%d 合并格=%d%n",
                        file.getFileName(), model.getTables().size(), model.getParagraphs().size(), merged);
                lines.add(String.format("| %s | %d | %d | %d |", file.getFileName(),
                        model.getTables().size(), model.getParagraphs().size(), merged));
            } catch (Exception e) {
                problems.add(file.getFileName() + " 解析异常: " + e);
            }
        }

        // 结果落到文件，避免控制台编码把中文统计打成乱码
        Files.createDirectories(Paths.get("target"));
        Files.writeString(Paths.get("target", "complex-grid-report.md"), String.join("\n", lines),
                java.nio.charset.StandardCharsets.UTF_8);

        assertThat(problems).as("网格结构问题").isEmpty();
    }

    private List<Path> docxFiles() {
        if (!Files.isDirectory(CORPUS)) {
            return List.of();
        }
        try (Stream<Path> stream = Files.list(CORPUS)) {
            return stream.filter(p -> p.toString().endsWith(".docx")).sorted().toList();
        } catch (Exception e) {
            return List.of();
        }
    }
}
