package com.example.oa.business.document.extract;

import com.example.oa.business.document.extract.model.FieldHit;
import com.example.oa.business.document.extract.model.FieldSpec;
import com.example.oa.business.document.extract.model.GridTable;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * B39 回归：真实接口上 docx 链路漏掉的 vessel / voyage / pol / pod。
 * <p>
 * 三份 fixture 是 12-07 准确度实测的原件（两列表格「标签 | 值」，模板 12 的字典行），
 * 标签里的英文是单证常见写法：{@code OceanVessel (船名)} —— PDF 抽取会丢空格，
 * docx 里本来就没有空格，而字典写的是 {@code Ocean Vessel}。
 * <p>
 * 断言 19/19 全中且 0 错填，就是为了钉住"归一化口径"这一层，而不是往字典里堆别名。
 */
class ExtractAccuracyRegressionTest {

    private static final Path FIXTURES = Paths.get("..", "test", "fixtures");

    private final DocGridParser parser = new DocGridParser();
    private final DirectionResolver directionResolver = new DirectionResolver();
    private final RuleFieldExtractor extractor = new RuleFieldExtractor();

    /** 模板 12 的字典行（sql/16-bl-field-dict-expand.sql）：label + synonyms 原样照抄 */
    private static List<FieldSpec> specs() {
        List<FieldSpec> specs = new ArrayList<>();
        specs.add(spec("bookingno", "委托编号", "Booking No", "Booking Number", "订舱号", "委托书编号"));
        specs.add(spec("operator", "订舱操作", "Operator", "操作员", "订舱员"));
        specs.add(spec("phone", "电话", "Tel", "Telephone", "联系电话", "TEL"));
        specs.add(spec("email", "邮箱", "Email", "E-mail", "Mail"));
        specs.add(spec("remark", "订舱备注", "Remark", "Remarks", "备注", "Note"));
        specs.add(spec("carrier", "船东", "Carrier", "承运人", "船公司"));
        specs.add(spec("vessel", "船名", "Ocean Vessel", "Vessel", "Vessel Name", "船舶"));
        specs.add(spec("voyage", "航次", "Voy No.", "Voyage", "Voyage No", "航次号"));
        specs.add(spec("containers", "箱量", "Total Containers", "No. of Containers", "Container Count", "箱型/箱量"));
        specs.add(spec("etd", "预计开船", "ETD", "Estimated Time of Departure", "开船日期", "起运日期"));
        specs.add(spec("pol", "装货港", "Port of Loading", "POL", "Load Port", "起运港"));
        specs.add(spec("pod", "卸货港", "Port of Discharge", "POD", "Discharge Port", "中转港"));
        specs.add(spec("placeofdelivery", "目的港", "Place of Delivery", "交货地", "交货地点"));
        specs.add(spec("containertype", "箱型", "Container Type", "箱型/箱量", "柜型"));
        return specs;
    }

    private static FieldSpec spec(String key, String... labels) {
        return new FieldSpec(key, new LinkedHashSet<>(List.of(labels)));
    }

    private Map<String, FieldHit> extract(String fileName, List<FieldSpec> specs) throws Exception {
        Path path = FIXTURES.resolve(fileName);
        assumeTrue(Files.exists(path), "fixture 缺失：" + path.toAbsolutePath());
        List<GridTable> tables;
        try (InputStream in = Files.newInputStream(path)) {
            tables = parser.parse(in);
        }
        directionResolver.resolveAll(tables, Set.of());
        return extractor.extract(tables, specs).stream()
                .collect(Collectors.toMap(FieldHit::getFieldKey, Function.identity(), (a, b) -> a, LinkedHashMap::new));
    }

    @Test
    void 用例A十个字段全部命中且零错填() throws Exception {
        Map<String, FieldHit> hits = extract("extract-accuracy-1.docx", specs());

        Map<String, String> expected = new LinkedHashMap<>();
        expected.put("bookingno", "BKG-2026-0001");
        expected.put("operator", "张三");
        expected.put("phone", "021-5888 1234");
        expected.put("email", "ops@example.com");
        expected.put("vessel", "EVER GIVEN");
        expected.put("voyage", "123E");
        expected.put("pol", "SHANGHAI");
        expected.put("pod", "BUSAN");
        expected.put("placeofdelivery", "SINGAPORE");
        expected.put("containers", "40HQ*2");

        expected.forEach((key, quote) -> assertThat(hits)
                .as("用例 A 字段 %s 期望 [%s]", key, quote)
                .containsKey(key));
        expected.forEach((key, quote) -> assertThat(hits.get(key).getQuote())
                .as("用例 A 字段 %s 不得错填", key)
                .isEqualTo(quote));
    }

    @Test
    void 用例B英数混排六个字段全部命中() throws Exception {
        Map<String, FieldHit> hits = extract("extract-accuracy-2.docx", specs());

        assertThat(hits.get("bookingno").getQuote()).isEqualTo("BK/2026/12/07-88");
        assertThat(hits.get("carrier").getQuote()).isEqualTo("MAERSK LINE");
        assertThat(hits.get("etd").getQuote()).isEqualTo("2026-12-20");
        assertThat(hits.get("placeofdelivery").getQuote()).isEqualTo("LOS ANGELES, CA");
        assertThat(hits.get("operator").getQuote()).isEqualTo("Li Si");
        assertThat(hits.get("phone").getQuote()).isEqualTo("+86 138 0000 0000");
    }

    @Test
    void 用例C船名命中且噪声行不产生命中() throws Exception {
        Map<String, FieldHit> hits = extract("extract-accuracy-3.docx", specs());

        assertThat(hits.get("vessel").getQuote()).isEqualTo("MSC OSCAR");
        assertThat(hits.get("bookingno").getQuote()).isEqualTo("BKG-C-001");
        assertThat(hits.get("containers").getQuote()).isEqualTo("20GP*5");
        // 噪声行（备注说明 / 内部备注）既不是标签也不是任何字段的值
        assertThat(hits.values())
                .extracting(FieldHit::getQuote)
                .doesNotContain("见附件（这行不是模板字段）", "不要外发");
    }

    @Test
    void 抹掉分隔符只用来对齐写法_不做子串匹配() throws Exception {
        // 精度护栏：把 "Port of Loading" 压成 portofloading 之后，
        // "Port" 仍然只是子串，不是等价标签 —— 宁可空着也不填错。
        List<GridTable> tables;
        try (InputStream in = Files.newInputStream(FIXTURES.resolve("extract-accuracy-1.docx"))) {
            tables = parser.parse(in);
        }
        directionResolver.resolveAll(tables, Set.of());

        List<FieldHit> hits = extractor.extract(tables, List.of(spec("pol", "Port")));

        assertThat(hits).isEmpty();
    }
}
