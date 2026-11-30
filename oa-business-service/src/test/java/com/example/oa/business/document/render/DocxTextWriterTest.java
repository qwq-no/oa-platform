package com.example.oa.business.document.render;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 段落字符区间写回：插入、替换、跨 run、多行。
 */
class DocxTextWriterTest {

    private final DocxTextWriter writer = new DocxTextWriter();

    @Test
    void 在冒号后插入值() throws Exception {
        byte[] base = docWithParagraphs("委托编号：");

        byte[] out = writer.write(base, List.of(
                new DocxTextWriter.TextEdit(0, 5, 0, "HT-2024-0912", null, null, null, null)));

        assertThat(text(out)).contains("委托编号：HT-2024-0912");
    }

    @Test
    void 替换下划线区间() throws Exception {
        byte[] base = docWithParagraphs("甲方：__________（盖章）");

        byte[] out = writer.write(base, List.of(
                new DocxTextWriter.TextEdit(0, 3, 10, "上海远洋物流有限公司", null, null, null, null)));

        String text = text(out);
        assertThat(text).contains("甲方：上海远洋物流有限公司（盖章）");
        // 下划线要被吃掉，不能残留
        assertThat(text).doesNotContain("____");
    }

    @Test
    void 跨多个run替换只留下值() throws Exception {
        // "乙方：" + "________" + "（签字）" 分三个 run，模拟 Word 里被拆开的一段
        byte[] base = docWithRuns("乙方：", "________", "（签字）");

        byte[] out = writer.write(base, List.of(
                new DocxTextWriter.TextEdit(0, 3, 8, "张三", null, null, null, null)));

        assertThat(text(out)).contains("乙方：张三（签字）");
    }

    @Test
    void 多行值写成换行而不是丢掉第二行() throws Exception {
        byte[] base = docWithParagraphs("地址：");

        byte[] out = writer.write(base, List.of(
                new DocxTextWriter.TextEdit(0, 3, 0, "上海市浦东新区\n外高桥保税区", null, null, null, null)));

        String text = text(out);
        assertThat(text).contains("上海市浦东新区");
        assertThat(text).contains("外高桥保税区");
    }

    @Test
    void 越界段落被跳过不抛异常() throws Exception {
        byte[] base = docWithParagraphs("只有一段");

        byte[] out = writer.write(base, List.of(
                new DocxTextWriter.TextEdit(99, 0, 0, "不该出现", null, null, null, null)));

        assertThat(text(out)).contains("只有一段");
        assertThat(text(out)).doesNotContain("不该出现");
    }

    private byte[] docWithParagraphs(String... texts) throws Exception {
        try (XWPFDocument doc = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            for (String text : texts) {
                doc.createParagraph().createRun().setText(text);
            }
            doc.write(out);
            return out.toByteArray();
        }
    }

    private byte[] docWithRuns(String... runTexts) throws Exception {
        try (XWPFDocument doc = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            XWPFParagraph p = doc.createParagraph();
            for (String text : runTexts) {
                p.createRun().setText(text);
            }
            doc.write(out);
            return out.toByteArray();
        }
    }

    private String text(byte[] docx) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(docx))) {
            doc.getParagraphs().forEach(p -> sb.append(p.getText()).append('\n'));
        }
        return sb.toString();
    }
}
