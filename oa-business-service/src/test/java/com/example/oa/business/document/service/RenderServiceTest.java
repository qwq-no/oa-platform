package com.example.oa.business.document.service;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class RenderServiceTest {

    /** 与 sample-template.docx 内的占位符一致 */
    private static final List<String> TEMPLATE_KEYS =
            List.of("contractNo", "shipper", "pol", "etd", "amount", "operator", "signDate");

    @Test
    void 占位符被字段值替换且不留残余() throws Exception {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("contractNo", "HT-2024-0912");
        values.put("shipper", "上海远洋物流有限公司");
        values.put("pol", "上海");
        values.put("etd", "2024-09-20");
        values.put("amount", "人民币 125,000.00 元");
        values.put("operator", "张三");
        values.put("signDate", "2024-09-19");

        String text = renderText(values);

        assertThat(text).contains("HT-2024-0912", "上海远洋物流有限公司", "张三", "2024-09-19");
        assertThat(text).doesNotContain("${contractNo}", "${operator}", "${signDate}");
    }

    @Test
    void 缺值字段保留占位符而不是渲染成空白() throws Exception {
        Map<String, String> values = Map.of("contractNo", "HT-1");

        String text = renderText(values);

        assertThat(text).contains("HT-1");
        // 关键行为：漏填要看得见，不能被静默替换成空串
        assertThat(text).contains("${shipper}", "${amount}");
    }

    @Test
    void 未在模板中的多余值不影响渲染() throws Exception {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("contractNo", "HT-2");
        values.put("notInTemplate", "忽略我");
        TEMPLATE_KEYS.forEach(k -> values.putIfAbsent(k, "v"));

        String text = renderText(values);

        assertThat(text).contains("HT-2");
        assertThat(text).doesNotContain("notInTemplate");
    }

    private String renderText(Map<String, String> values) throws Exception {
        byte[] docx;
        try (InputStream in = getClass().getResourceAsStream("/documents/sample-template.docx")) {
            assertThat(in).isNotNull();
            docx = RenderService.renderToBytes(in, values, TEMPLATE_KEYS);
        }
        return extractText(docx);
    }

    private String extractText(byte[] docx) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(docx))) {
            for (XWPFParagraph p : doc.getParagraphs()) {
                sb.append(p.getText()).append('\n');
            }
            for (XWPFTable table : doc.getTables()) {
                for (XWPFTableRow row : table.getRows()) {
                    row.getTableCells().forEach(c -> sb.append(c.getText()).append('|'));
                    sb.append('\n');
                }
            }
        }
        return sb.toString();
    }
}
