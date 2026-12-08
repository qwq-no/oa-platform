package com.example.oa.business.kb.support;

import com.example.oa.common.exception.BusinessException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * front-matter 解析口径（B47）：
 * 六个键、只认 {@code key: value}、缺 title 回退 H1、都没有则报错带文件名。
 */
class KbMarkdownTest {

    private static String fixture(String name) throws Exception {
        return Files.readString(Path.of("src", "test", "resources", "kb", "制度", name),
                StandardCharsets.UTF_8);
    }

    @Test
    void 解析四个字段() throws Exception {
        KbMarkdown.MarkdownDoc doc = KbMarkdown.parse(fixture("差旅费管理办法-样例.md"), "样例.md");

        assertThat(doc.frontMatter()).isNotNull();
        assertThat(doc.frontMatter().title()).isEqualTo("差旅费管理办法（样例）");
        assertThat(doc.frontMatter().category()).isEqualTo("制度");
        assertThat(doc.frontMatter().effectiveDate()).hasToString("2026-01-01");
        assertThat(doc.frontMatter().version()).isEqualTo("v1");
        // 空串按"全员"处理，读出来就是空串，不塞 null
        assertThat(doc.frontMatter().deptScope()).isEmpty();
        assertThat(doc.frontMatter().roleScope()).isEmpty();
        assertThat(doc.body()).doesNotContain("title:").startsWith("# 差旅费管理办法（样例）");
    }

    @Test
    void 缺title回退正文首个H1() throws Exception {
        String raw = Files.readString(
                Path.of("src", "test", "resources", "kb", "系统说明", "无标题回退.md"),
                StandardCharsets.UTF_8);

        KbMarkdown.MarkdownDoc doc = KbMarkdown.parse(raw, "无标题回退.md");

        assertThat(doc.frontMatter().title()).isNull();
        assertThat(doc.firstH1()).isEqualTo("无标题回退样例");
        assertThat(KbMarkdown.requireTitle(doc, "无标题回退.md")).isEqualTo("无标题回退样例");
    }

    @Test
    void 没有title也没有H1则报错并带文件名() {
        KbMarkdown.MarkdownDoc doc = KbMarkdown.parse("## 1 总则\n\n正文一段。\n", "坏文件.md");

        assertThatThrownBy(() -> KbMarkdown.requireTitle(doc, "坏文件.md"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("坏文件.md");
    }

    @Test
    void frontMatter不支持数组和嵌套() {
        assertThatThrownBy(() -> KbMarkdown.parse("---\ndept_scope:\n  - 信息部\n  - 行政部\n---\n正文", "a.md"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("数组");
        assertThatThrownBy(() -> KbMarkdown.parse("---\ntags: [a, b]\n---\n正文", "a.md"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("a.md");
        assertThatThrownBy(() -> KbMarkdown.parse("---\nmeta: {a: 1}\n---\n正文", "a.md"))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void 未知键报错而不是静默忽略() {
        assertThatThrownBy(() -> KbMarkdown.parse("---\ntitel: 打错的键\n---\n# 标题", "b.md"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("titel");
    }

    @Test
    void 没有frontMatter块也能解析() {
        KbMarkdown.MarkdownDoc doc = KbMarkdown.parse("# 只有标题\n\n正文。\n", "c.md");

        assertThat(doc.frontMatter()).isNull();
        assertThat(KbMarkdown.requireTitle(doc, "c.md")).isEqualTo("只有标题");
    }

    @Test
    void effectiveDate写错格式报错() {
        assertThatThrownBy(() -> KbMarkdown.parse("---\neffective_date: 2026年1月1日\n---\n# t", "d.md"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("effective_date");
    }
}
