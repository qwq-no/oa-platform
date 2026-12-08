package com.example.oa.business.kb.support;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 切分口径（B47 第八节）：幂等、章节路径、短节合并、长节拆分、代码块/表格不切。
 */
class MarkdownChunkerTest {

    private static KbMarkdown.MarkdownDoc load(String dir, String name) throws Exception {
        String raw = Files.readString(Path.of("src", "test", "resources", "kb", dir, name),
                StandardCharsets.UTF_8);
        return KbMarkdown.parse(raw, name);
    }

    private static List<MarkdownChunker.Draft> chunkOf(KbMarkdown.MarkdownDoc doc) {
        return MarkdownChunker.chunk(KbMarkdown.requireTitle(doc, "fixture"), doc.body());
    }

    private static int len(String text) {
        return (int) text.chars().filter(c -> !Character.isWhitespace(c)).count();
    }

    @Test
    void 三份fixture的章节路径精确匹配() throws Exception {
        List<String> paths1 = chunkOf(load("制度", "差旅费管理办法-样例.md")).stream()
                .map(MarkdownChunker.Draft::headingPath).collect(Collectors.toList());
        assertThat(paths1).containsExactly(
                "差旅费管理办法（样例） §1 总则",
                "差旅费管理办法（样例） §2 住宿标准",
                "差旅费管理办法（样例） §3 交通标准");

        List<MarkdownChunker.Draft> c2 = chunkOf(load("系统说明", "样例系统说明.md"));
        assertThat(c2.get(0).headingPath()).isEqualTo("样例系统说明 §1 概述 §1.1 长期流程");
        assertThat(c2.get(c2.size() - 1).headingPath()).isEqualTo("样例系统说明 §2 表格与代码");
        // 只有标题、没有正文的节不产生块
        assertThat(c2).noneMatch(d -> d.headingPath().endsWith("§1 概述"));

        List<MarkdownChunker.Draft> c3 = chunkOf(load("系统说明", "无标题回退.md"));
        assertThat(c3).hasSize(1);
        assertThat(c3.get(0).headingPath()).isEqualTo("无标题回退样例 §2 正文");
    }

    @Test
    void 同一份md连切两次结果完全一致() throws Exception {
        KbMarkdown.MarkdownDoc doc = load("系统说明", "样例系统说明.md");

        List<MarkdownChunker.Draft> first = MarkdownChunker.chunk(
                KbMarkdown.requireTitle(doc, "样例"), doc.body());
        List<MarkdownChunker.Draft> second = MarkdownChunker.chunk(
                KbMarkdown.requireTitle(doc, "样例"), doc.body());

        assertThat(second).isEqualTo(first);
    }

    @Test
    void 短节并入同父节_整节一块() throws Exception {
        List<MarkdownChunker.Draft> drafts = chunkOf(load("制度", "差旅费管理办法-样例.md"));

        MarkdownChunker.Draft general = drafts.get(0);
        assertThat(general.headingPath()).isEqualTo("差旅费管理办法（样例） §1 总则");
        // 1.1 与 1.2 两节都并入 §1，标题行也留在正文里（否则检索不到"适用范围"）
        assertThat(general.content())
                .contains("1.1 目的").contains("1.2 适用范围")
                .contains("控制差旅成本").contains("市内交通费用");
        assertThat(len(general.content())).isLessThan(MarkdownChunker.SPLIT_ABOVE);
    }

    @Test
    void 长节拆成多块_每块不超过500字_且带上一块最后一句() throws Exception {
        List<MarkdownChunker.Draft> drafts = chunkOf(load("系统说明", "样例系统说明.md"));
        List<MarkdownChunker.Draft> longPart = drafts.stream()
                .filter(d -> d.headingPath().endsWith("§1.1 长期流程"))
                .toList();

        assertThat(longPart.size()).isGreaterThanOrEqualTo(2);
        for (MarkdownChunker.Draft d : longPart) {
            assertThat(len(d.content())).isLessThanOrEqualTo(MarkdownChunker.SPLIT_ABOVE);
        }
        String overlap = MarkdownChunker.lastSentence(longPart.get(0).content());
        assertThat(overlap).isNotEmpty();
        assertThat(longPart.get(1).content()).startsWith(overlap);
        // 拆分不能丢内容：每块都还有正文，不是空壳
        assertThat(longPart).allMatch(d -> len(d.content()) > 100);
    }

    @Test
    void 代码块与表格不切开() {
        String para = "这是一段用来把正文撑长的说明文字，内容本身并不重要，只为了让切分超长。".repeat(8);
        String code = "```text\n第一行代码\n\n第三行代码\n```";
        String table = "| 列一 | 列二 |\n| --- | --- |\n"
                + "| 值一 | 值二 |\n".repeat(20);
        String body = "## 1 混合节\n\n" + para + "\n\n" + code + "\n\n" + table + "\n\n" + para;

        List<MarkdownChunker.Draft> drafts = MarkdownChunker.chunk("混合样例", body);

        assertThat(drafts.size()).isGreaterThanOrEqualTo(2);
        assertThat(drafts).anySatisfy(d -> {
            assertThat(d.content()).contains("```text").contains("第三行代码");
            // 围栏必须成对出现在同一块里，否则渲染出来是半截代码
            assertThat(d.content().split("```", -1).length - 1).isEqualTo(2);
        });
        assertThat(drafts).anySatisfy(d -> {
            assertThat(d.content()).contains("| 列一 | 列二 |").contains("| --- | --- |");
            assertThat(d.content().split("\\| 值一 \\| 值二 \\|", -1).length - 1).isEqualTo(20);
        });
        for (MarkdownChunker.Draft d : drafts) {
            assertThat(len(d.content())).isLessThanOrEqualTo(MarkdownChunker.SPLIT_ABOVE);
        }
    }

    @Test
    void 纯标题与分隔线块被丢弃() throws Exception {
        List<MarkdownChunker.Draft> drafts = chunkOf(load("系统说明", "无标题回退.md"));

        assertThat(drafts).hasSize(1);
        assertThat(drafts.get(0).content())
                .doesNotContain("只有标题")
                .doesNotContain("1.1 空节");
    }

    @Test
    void H1不进正文_标题只在headingPath里() throws Exception {
        List<MarkdownChunker.Draft> drafts = chunkOf(load("制度", "差旅费管理办法-样例.md"));

        assertThat(drafts).allMatch(d -> !d.content().contains("# 差旅费管理办法（样例）"));
    }

    @Test
    void 空正文不产生块() {
        assertThat(MarkdownChunker.chunk("空样例", "\n\n# 空样例\n\n")).isEmpty();
    }
}
