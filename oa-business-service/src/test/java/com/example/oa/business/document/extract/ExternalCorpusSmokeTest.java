package com.example.oa.business.document.extract;

import com.example.oa.business.document.extract.model.FieldHit;
import com.example.oa.business.document.extract.model.FieldSpec;
import com.example.oa.business.document.extract.model.GridTable;
import com.example.oa.business.document.extract.model.TableDirection;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 外部真实样本冒烟（提单类）。样本不随仓库分发，目录不存在时跳过。
 * <p>
 * 目录约定：{@code test/fixtures/external/*.docx}，已加入 .gitignore。
 */
class ExternalCorpusSmokeTest {

    private static final Path CORPUS = Paths.get("..", "test", "fixtures", "external");

    private final DocGridParser parser = new DocGridParser();
    private final DirectionResolver directionResolver = new DirectionResolver();
    private final RuleFieldExtractor extractor = new RuleFieldExtractor();

    /** 提单常见字段，标签同时覆盖英文全称、缩写与带注解写法 */
    private static List<FieldSpec> billOfLadingSpecs() {
        return List.of(
                spec("shipper", "Shipper", "Shipper/Exporter"),
                spec("consignee", "Consignee", "To the Order of"),
                spec("notify", "Notify", "Notify Party", "NOTIFY PARTY"),
                spec("pol", "Port of Loading", "POL", "Load Port"),
                spec("pod", "Port of Discharge", "POD", "Discharge Port"),
                spec("containers", "Total Containers", "No. of Containers", "Container Count")
        );
    }

    private static FieldSpec spec(String key, String... labels) {
        return new FieldSpec(key, new LinkedHashSet<>(List.of(labels)));
    }

    @Test
    void 外部提单样本应能解析出表格并抽到主要字段() {
        List<Path> files = docxFiles();
        if (files.isEmpty()) {
            return; // 无外部样本时静默跳过
        }

        List<String> failures = new ArrayList<>();
        for (Path file : files) {
            try (InputStream in = Files.newInputStream(file)) {
                List<GridTable> tables = parser.parse(in);
                assertThat(tables).as(file.getFileName() + " 应至少解析出 1 张表").isNotEmpty();

                directionResolver.resolveAll(tables, Set.of());
                List<FieldHit> hits = extractor.extract(tables, billOfLadingSpecs());

                long matched = hits.size();
                Set<String> missing = billOfLadingSpecs().stream()
                        .map(FieldSpec::getKey)
                        .filter(k -> hits.stream().noneMatch(h -> h.getFieldKey().equals(k)))
                        .collect(Collectors.toCollection(java.util.LinkedHashSet::new));
                System.out.printf("%-28s 表=%d 方向=%s 命中=%d/6 缺失=%s%n",
                        file.getFileName(), tables.size(), tables.get(0).getDirection(), matched, missing);

                if (matched < 4) {
                    failures.add(file.getFileName() + " 仅命中 " + matched + " 个字段");
                }
            } catch (Exception e) {
                failures.add(file.getFileName() + " 解析异常: " + e.getMessage());
            }
        }

        assertThat(failures).as("外部样本抽取不足 4 个字段").isEmpty();
    }

    private Map<String, String> summary(List<FieldHit> hits) {
        return hits.stream().collect(Collectors.toMap(FieldHit::getFieldKey, FieldHit::getQuote, (a, b) -> a));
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
