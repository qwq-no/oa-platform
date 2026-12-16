package com.example.oa.business.document.render;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 定位框画值的折行禁则：收尾标点不落行首、开头符不落行尾，普通句子折行不变。
 */
class PdfLayoutRendererWrapTest {

    private static final float SIZE = 10f;

    private List<String> wrap(String text, String widthSample) throws Exception {
        CjkFontLoader loader = new CjkFontLoader();
        ReflectionTestUtils.setField(loader, "preferredPath", "C:/Windows/Fonts/simfang.ttf");
        try (PDDocument doc = new PDDocument()) {
            PDFont font = loader.load(doc);
            assertThat(font).as("测试环境需有中文字体").isNotNull();
            float maxWidth = font.getStringWidth(widthSample) / 1000f * SIZE;
            return new PdfLayoutRenderer(loader).wrap(font, text, SIZE, maxWidth, 10);
        }
    }

    @Test
    void 收尾标点不落行首_逗号跟着上一行() throws Exception {
        // 宽度刚好两字：贪心会在「上海」后断，下一个字符是「，」——禁则要求带回上一行
        List<String> lines = wrap("上海，东方明珠", "上海");

        assertThat(lines.get(0)).isEqualTo("上海，");
        assertThat(lines).noneMatch(line -> line.startsWith("，"));
        assertThat(lines).containsExactly("上海，", "东方", "明珠");
    }

    @Test
    void 连续收尾标点一起跟着上一行() throws Exception {
        List<String> lines = wrap("上海。）后", "上海");

        assertThat(lines).containsExactly("上海。）", "后");
        assertThat(lines).noneMatch(line -> "，。、；：！？）》】」』”’…·%".indexOf(line.charAt(0)) >= 0);
    }

    @Test
    void 开头符不落行尾_左括号挪到下一行() throws Exception {
        // 宽度刚好「上海（」：贪心会在「（」后断，禁则要求把「（」挪到下一行开头
        List<String> lines = wrap("上海（东方明珠", "上海（");

        assertThat(lines.get(0)).isEqualTo("上海");
        assertThat(lines).noneMatch(line -> line.endsWith("（"));
        assertThat(lines).containsExactly("上海", "（东方", "明珠");
    }

    @Test
    void 结尾收尾标点被带回后不会多出空行() throws Exception {
        List<String> lines = wrap("上海，", "上海");

        assertThat(lines).containsExactly("上海，");
    }

    @Test
    void 普通句子折行结果不变() throws Exception {
        List<String> lines = wrap("上海市浦东新区", "上海市浦");

        assertThat(lines).containsExactly("上海市浦", "东新区");
    }
}
