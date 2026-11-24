package com.example.oa.business.document.extract;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class PlaceholderParserTest {

    @Test
    void 扫描段落与表格中的占位符并按顺序去重() throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/documents/sample-template.docx")) {
            assertThat(in).isNotNull();
            Set<String> keys = PlaceholderParser.parse(in);

            assertThat(keys).containsExactly(
                    "contractNo", "shipper", "pol", "etd", "amount", "operator", "signDate");
        }
    }

    @Test
    void 支持同一段落多个占位符与去重() {
        Set<String> keys = PlaceholderParser.parseText("经办人：${operator}，复核：${operator}，日期：${signDate}");
        assertThat(keys).containsExactly("operator", "signDate");
    }

    @Test
    void 非法与空占位符不采集() {
        Set<String> keys = PlaceholderParser.parseText("空 ${} 与超长 ${" + "x".repeat(80) + "}");
        assertThat(keys).isEmpty();
    }

    @Test
    void 纯文本无占位符返回空集() {
        assertThat(PlaceholderParser.parseText("货物运输委托书"))
                .isEqualTo(new java.util.LinkedHashSet<String>());
    }

    @Test
    void 字段键可用列表表达模板所需字段() {
        Set<String> keys = PlaceholderParser.parseText("${a} ${b}");
        List<String> list = keys.stream().toList();
        assertThat(list).containsExactly("a", "b");
    }
}
