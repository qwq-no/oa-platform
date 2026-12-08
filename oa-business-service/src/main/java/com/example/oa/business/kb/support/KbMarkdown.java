package com.example.oa.business.kb.support;

import com.example.oa.common.exception.BusinessException;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 语料 md 的极简 front-matter 解析（不引 YAML 库）。
 * <p>
 * 只认 {@code key: value} 六种键：{@code title / category / effective_date / version /
 * dept_scope / role_scope}。**不支持嵌套与数组**，遇到就直接报错并带文件名——
 * 语料是批量生成后人工维护的，静默吞掉写错的键会让「标题为空」变成难查的故障。
 */
public final class KbMarkdown {

    /** front-matter 可识别的键（小写比较）。 */
    private static final Set<String> KNOWN_KEYS = Set.of(
            "title", "category", "effective_date", "version", "dept_scope", "role_scope");

    private KbMarkdown() {
    }

    /**
     * 解析结果：front-matter + 正文（已去掉 front-matter 块）+ 首个 H1。
     *
     * @param frontMatter front-matter；文件没有该块时为 {@code null}
     * @param body        正文（front-matter 之后的内容，行尾统一为 {@code \n}）
     * @param firstH1     正文首个 {@code # } 标题，没有则 {@code null}
     */
    public record MarkdownDoc(KbFrontMatter frontMatter, String body, String firstH1) {

        /** 标题：front-matter 优先，其次首个 H1；两者都没有返回 {@code null}（调用方要报错）。 */
        public String resolvedTitle() {
            if (frontMatter != null && notBlank(frontMatter.title())) {
                return frontMatter.title().trim();
            }
            return notBlank(firstH1) ? firstH1.trim() : null;
        }
    }

    /**
     * @param raw      文件全文（允许带 BOM）
     * @param fileName 仅用于报错信息
     */
    public static MarkdownDoc parse(String raw, String fileName) {
        if (raw == null) {
            throw new BusinessException("语料为空：" + fileName);
        }
        String text = raw.replace("\r\n", "\n").replace("\r", "\n");
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }

        KbFrontMatter frontMatter = null;
        String body = text;
        String[] lines = text.split("\n", -1);
        if (lines.length > 0 && "---".equals(lines[0].trim())) {
            int close = -1;
            for (int i = 1; i < lines.length; i++) {
                if ("---".equals(lines[i].trim())) {
                    close = i;
                    break;
                }
            }
            if (close < 0) {
                throw new BusinessException("front-matter 没有闭合的 ---：" + fileName);
            }
            frontMatter = parseFrontMatter(lines, close, fileName);
            body = String.join("\n", java.util.Arrays.copyOfRange(lines, close + 1, lines.length));
        }
        body = body.strip();
        return new MarkdownDoc(frontMatter, body, firstH1(body));
    }

    private static KbFrontMatter parseFrontMatter(String[] lines, int close, String fileName) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 1; i < close; i++) {
            String line = lines[i];
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            if (trimmed.startsWith("- ") || trimmed.startsWith("[") || trimmed.startsWith("{")) {
                throw new BusinessException("front-matter 不支持数组/嵌套（第 " + (i + 1) + " 行）：" + fileName);
            }
            int colon = line.indexOf(':');
            if (colon <= 0) {
                throw new BusinessException("front-matter 需为 key: value（第 " + (i + 1) + " 行）：" + fileName);
            }
            String key = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
            String value = line.substring(colon + 1).trim();
            if (value.startsWith("[") || value.startsWith("{")) {
                throw new BusinessException("front-matter 不支持数组/嵌套：" + key + "：" + fileName);
            }
            if (!KNOWN_KEYS.contains(key)) {
                throw new BusinessException("front-matter 出现未知键 " + key + "：" + fileName);
            }
            map.put(key, unquote(value));
        }

        LocalDate effectiveDate = null;
        String date = map.get("effective_date");
        if (notBlank(date)) {
            try {
                effectiveDate = LocalDate.parse(date.trim());
            } catch (DateTimeParseException e) {
                throw new BusinessException("effective_date 不是 yyyy-MM-dd：" + date + "：" + fileName);
            }
        }
        return new KbFrontMatter(
                map.get("title"),
                map.get("category"),
                effectiveDate,
                map.get("version"),
                map.get("dept_scope"),
                map.get("role_scope"));
    }

    private static String unquote(String value) {
        if (value.length() >= 2) {
            char first = value.charAt(0);
            char last = value.charAt(value.length() - 1);
            if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
                return value.substring(1, value.length() - 1).trim();
            }
        }
        return value;
    }

    /**
     * 取标题：front-matter 优先，回退正文首个 H1；两者都没有就报错并带文件名——
     * 允许一篇无标题的语料落库，等于允许它永远检索不到。
     */
    public static String requireTitle(MarkdownDoc doc, String fileName) {
        String title = doc.resolvedTitle();
        if (title == null) {
            throw new BusinessException("缺少 title 且正文没有 H1：" + fileName);
        }
        return title;
    }

    private static String firstH1(String body) {        for (String line : body.split("\n", -1)) {
            String trimmed = line.strip();
            if (trimmed.startsWith("# ") && !trimmed.startsWith("## ")) {
                return trimmed.substring(2).strip();
            }
        }
        return null;
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }
}
