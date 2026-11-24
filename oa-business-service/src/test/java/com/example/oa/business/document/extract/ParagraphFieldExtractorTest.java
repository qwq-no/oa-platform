package com.example.oa.business.document.extract;

import com.example.oa.business.document.extract.model.FieldHit;
import com.example.oa.business.document.extract.model.FieldSpec;
import com.example.oa.business.document.extract.model.ParagraphLine;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 段落式表单：没有表格，只有"标签：值"的正文。托书、切结书、申报单属这一类。
 */
class ParagraphFieldExtractorTest {

    private final DocGridParser parser = new DocGridParser();
    private final ParagraphFieldExtractor extractor = new ParagraphFieldExtractor();

    private static FieldSpec spec(String key, String... labels) {
        return new FieldSpec(key, new LinkedHashSet<>(List.of(labels)));
    }

    @Test
    void 无表格文档也能抽出段落字段() throws Exception {
        List<ParagraphLine> lines;
        try (InputStream in = getClass().getResourceAsStream("/documents/sample-paragraph-form.docx")) {
            assertThat(in).isNotNull();
            DocModel model = parser.parseAll(in);
            assertThat(model.getTables()).as("该样例本身没有表格").isEmpty();
            lines = model.getParagraphs();
        }

        List<FieldSpec> specs = List.of(
                spec("vesselVoyage", "船名/航次"),
                spec("soNo", "S/O"),
                spec("address", "地址"),
                spec("tel", "電話", "电话"),
                spec("contact", "聯繫人", "联系人")
        );

        Map<String, FieldHit> hits = extractor.extract(lines, specs).stream()
                .collect(Collectors.toMap(FieldHit::getFieldKey, Function.identity()));

        assertThat(hits.get("vesselVoyage").getQuote()).isEqualTo("EVER GIVEN V.2409");
        assertThat(hits.get("soNo").getQuote()).isEqualTo("SO-2024-0001");
        assertThat(hits.get("address").getQuote()).isEqualTo("台北市中山區南京東路二段 100 號");
        assertThat(hits.get("tel").getQuote()).isEqualTo("02-2511-0000");
        assertThat(hits.get("contact").getQuote()).isEqualTo("王小明");

        // 位置用 tableIndex=-1 标记"来自段落"，row 是段落序号
        assertThat(hits.get("soNo").getTableIndex()).isEqualTo(-1);
        assertThat(hits.get("soNo").getRow()).isGreaterThanOrEqualTo(0);
    }

    @Test
    void 值末尾的下划线与空格被清理() {
        ParagraphLine line = new ParagraphLine(3, "合同编号：HT-2024-0912______   备注：无");
        List<FieldHit> hits = extractor.extract(List.of(line),
                List.of(spec("contractNo", "合同编号"), spec("remark", "备注")));

        Map<String, String> byKey = hits.stream()
                .collect(Collectors.toMap(FieldHit::getFieldKey, FieldHit::getQuote));
        assertThat(byKey.get("contractNo")).isEqualTo("HT-2024-0912");
        assertThat(byKey.get("remark")).isEqualTo("无");
    }

    @Test
    void 空值段落不产生命中_宁可空着也不瞎填() {
        ParagraphLine line = new ParagraphLine(0, "船名/航次：        S/O：");
        List<FieldHit> hits = extractor.extract(List.of(line),
                List.of(spec("vesselVoyage", "船名/航次"), spec("soNo", "S/O")));

        assertThat(hits).isEmpty();
    }
}
