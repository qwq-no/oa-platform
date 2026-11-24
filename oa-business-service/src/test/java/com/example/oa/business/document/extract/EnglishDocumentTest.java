package com.example.oa.business.document.extract;

import com.example.oa.business.document.extract.model.FieldHit;
import com.example.oa.business.document.extract.model.FieldSpec;
import com.example.oa.business.document.extract.model.GridTable;
import com.example.oa.business.document.extract.model.TableDirection;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 英文单证回归：同一套解析与抽取逻辑，不经任何语言特判即可工作。
 */
class EnglishDocumentTest {

    private final DocGridParser parser = new DocGridParser();
    private final DirectionResolver directionResolver = new DirectionResolver();
    private final RuleFieldExtractor extractor = new RuleFieldExtractor();

    private List<GridTable> tables;

    @BeforeEach
    void setUp() throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/documents/sample-booking-en.docx")) {
            assertThat(in).isNotNull();
            tables = parser.parse(in);
        }
        directionResolver.resolveAll(tables, Set.of());
    }

    @Test
    void 英文两列表格解析为11行2列并判为横向() {
        assertThat(tables).hasSize(1);
        GridTable table = tables.get(0);
        assertThat(table.getRowCount()).isEqualTo(11);
        assertThat(table.getColCount()).isEqualTo(2);
        assertThat(table.getDirection()).isEqualTo(TableDirection.HORIZONTAL);
        assertThat(table.at(0, 0).getText()).isEqualTo("Booking No.");
        assertThat(table.at(0, 1).getText()).isEqualTo("BK-2024-7788");
    }

    @Test
    void 英文标签可抽取字段并带回溯位置() {
        List<FieldSpec> specs = List.of(
                new FieldSpec("bookingNo", new LinkedHashSet<>(List.of("Booking No.", "Booking Number"))),
                new FieldSpec("shipper", new LinkedHashSet<>(List.of("Shipper"))),
                new FieldSpec("pol", new LinkedHashSet<>(List.of("Port of Loading"))),
                new FieldSpec("etd", new LinkedHashSet<>(List.of("ETD")))
        );

        Map<String, FieldHit> hits = extractor.extract(tables, specs).stream()
                .collect(Collectors.toMap(FieldHit::getFieldKey, Function.identity()));

        assertThat(hits.get("bookingNo").getQuote()).isEqualTo("BK-2024-7788");
        assertThat(hits.get("shipper").getQuote()).isEqualTo("SHANGHAI OCEAN LOGISTICS CO., LTD.");
        assertThat(hits.get("pol").getQuote()).isEqualTo("SHANGHAI");
        assertThat(hits.get("etd").getQuote()).isEqualTo("2024-09-20");
        assertThat(hits.get("pol").getRow()).isEqualTo(3);
    }

    @Test
    void 多词英文标签仍被识别为标签() {
        // "Port of Discharge" 有 16 个字符，超过中文标签上限，但不能因此被当成值
        GridTable table = tables.get(0);
        assertThat(directionResolver.isLabelLike(table.at(4, 0), Set.of())).isTrue();
        // 含数字的值不会被误判成标签
        assertThat(directionResolver.isLabelLike(table.at(0, 1), Set.of())).isFalse();
    }
}
