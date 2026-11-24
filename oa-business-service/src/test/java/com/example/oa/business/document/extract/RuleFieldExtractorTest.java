package com.example.oa.business.document.extract;

import com.example.oa.business.document.extract.model.FieldHit;
import com.example.oa.business.document.extract.model.FieldSpec;
import com.example.oa.business.document.extract.model.GridTable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class RuleFieldExtractorTest {

    private final DocGridParser parser = new DocGridParser();
    private final DirectionResolver directionResolver = new DirectionResolver();
    private final RuleFieldExtractor extractor = new RuleFieldExtractor();

    private List<GridTable> tables;

    @BeforeEach
    void setUp() throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/documents/sample-contract.docx")) {
            tables = parser.parse(in);
        }
        directionResolver.resolveAll(tables, Set.of());
    }

    private static FieldSpec spec(String key, String... labels) {
        return new FieldSpec(key, new LinkedHashSet<>(List.of(labels)));
    }

    private static Map<String, FieldHit> byKey(List<FieldHit> hits) {
        return hits.stream().collect(Collectors.toMap(FieldHit::getFieldKey, Function.identity()));
    }

    @Test
    void 按标签抽取四个字段并带回溯位置() {
        List<FieldSpec> specs = List.of(
                spec("contractNo", "合同编号", "合同号"),
                spec("shipper", "托运人"),
                spec("pol", "起运港"),
                spec("etd", "开船日期")
        );

        Map<String, FieldHit> hits = byKey(extractor.extract(tables, specs));

        assertThat(hits).containsKeys("contractNo", "shipper", "pol", "etd");
        assertThat(hits.get("contractNo").getQuote()).isEqualTo("HT-2024-0912");
        assertThat(hits.get("shipper").getQuote()).isEqualTo("上海远洋物流有限公司");
        assertThat(hits.get("pol").getQuote()).isEqualTo("上海");
        assertThat(hits.get("etd").getQuote()).isEqualTo("2024-09-20");

        FieldHit contract = hits.get("contractNo");
        assertThat(contract.getTableIndex()).isZero();
        assertThat(contract.getRow()).isZero();
        assertThat(contract.getCol()).isEqualTo(1);
        assertThat(contract.getMatchType()).isEqualTo(FieldHit.MatchType.LABEL_EXACT);
        assertThat(contract.getConfidence()).isGreaterThan(0.9);
    }

    @Test
    void 同义词标签也能命中() {
        // "合同" 是 "合同编号" 的子串，走包含匹配；真实同义词应写全称别名
        List<FieldSpec> specs = List.of(spec("contractNo", "合同"));

        Map<String, FieldHit> hits = byKey(extractor.extract(tables, specs));

        assertThat(hits).containsKey("contractNo");
        assertThat(hits.get("contractNo").getQuote()).isEqualTo("HT-2024-0912");
        assertThat(hits.get("contractNo").getMatchType()).isEqualTo(FieldHit.MatchType.LABEL_CONTAINS);
    }

    @Test
    void 无标签时可退化为正则抽取() {
        FieldSpec amount = new FieldSpec("amount", Set.of(),
                Pattern.compile("人民币\\s*([\\d,]+\\.\\d{2})"));
        FieldSpec date = new FieldSpec("anyDate", Set.of(),
                Pattern.compile("(20\\d{2}-\\d{2}-\\d{2})"));

        Map<String, FieldHit> hits = byKey(extractor.extract(tables, List.of(amount, date)));

        assertThat(hits.get("amount").getQuote()).isEqualTo("125,000.00");
        assertThat(hits.get("amount").getMatchType()).isEqualTo(FieldHit.MatchType.REGEX);
        assertThat(hits.get("anyDate").getQuote()).isEqualTo("2024-09-20");
    }

    @Test
    void 不存在的字段不产生结果_保证名录完整性可校验() {
        List<FieldSpec> specs = List.of(
                spec("contractNo", "合同编号"),
                spec("notExists", "质保期")
        );

        List<FieldHit> hits = extractor.extract(tables, specs);

        Map<String, FieldHit> map = byKey(hits);
        assertThat(map).containsKey("contractNo");
        assertThat(map).doesNotContainKey("notExists");
        assertThat(hits).hasSize(1);
    }
}
