package com.example.oa.business.kb.support;

import java.util.ArrayList;
import java.util.List;

/**
 * 答案排版收口（B51 / {@code D-21}）。
 * <p>
 * 提示词已经要求"一段话、≤120 汉字"，但模型仍会偶发 Markdown 小标题、项目符号、多段；
 * 这里做两件事，<b>都不改变语义</b>：
 * <ol>
 *   <li><b>清洗排版</b>：去掉行首的 {@code #} / {@code -} / {@code *} / {@code >} 等标记、去掉加粗星号，
 *       再把多段拼成一段（中文句子之间不插空格，英文/数字相邻才插一个空格）；</li>
 *   <li><b>量长度</b>：汉字数用 {@link #HARD_HANZI} 判超长（超了只记 WARN，不硬截断——截断会切坏句子），
 *       段数按<b>模型原始输出</b>数，用来统计"是不是一段话"。</li>
 * </ol>
 * 引用角标 {@code [1]} 是答案的一部分，清洗时保留。
 */
public final class AnswerShaper {

    /** 舒适区：提示词按这个数约束。 */
    public static final int COMFORT_HANZI = 120;
    /** 硬上限：超过只 WARN，作为"提示词没收敛"的信号（不截断）。 */
    public static final int HARD_HANZI = 160;

    private AnswerShaper() {
    }

    /** 收口后的答案：{@code text} 是一段话，{@code hanzi} 是汉字数，{@code paragraphs} 是原始段数。 */
    public record Shaped(String text, int hanzi, int paragraphs) {

        public boolean tooLong() {
            return hanzi > HARD_HANZI;
        }

        public boolean singleParagraph() {
            return paragraphs <= 1;
        }
    }

    /**
     * 拒答的答案不入正文：正文、汉字数、段数一律记 0，
     * 这样 {@code SELECT AVG(answer_len)} 统计的是"真正给出的答案"，不被拒答的 0 段污染成 NaN。
     */
    public static Shaped shape(boolean refused, String raw) {
        if (refused) {
            return new Shaped("", 0, 0);
        }
        return shape(raw);
    }

    public static Shaped shape(String raw) {
        if (raw == null || raw.isBlank()) {
            return new Shaped("", 0, 0);
        }
        String normalized = raw.replace("\r\n", "\n").replace('\r', '\n');
        List<String> paragraphs = new ArrayList<>();
        for (String line : normalized.split("\n")) {
            String cleaned = stripLine(line);
            if (!cleaned.isEmpty()) {
                paragraphs.add(cleaned);
            }
        }
        if (paragraphs.isEmpty()) {
            return new Shaped("", 0, 0);
        }
        StringBuilder merged = new StringBuilder();
        for (String paragraph : paragraphs) {
            if (merged.length() > 0 && needsSpace(merged.charAt(merged.length() - 1), paragraph.charAt(0))) {
                merged.append(' ');
            }
            merged.append(paragraph);
        }
        String text = merged.toString().trim();
        return new Shaped(text, hanziCount(text), paragraphs.size());
    }

    /** 汉字数（CJK 统一表意文字 + 扩展 A）；数字、英文、标点、{@code [1]} 都不算。 */
    public static int hanziCount(String text) {
        if (text == null) {
            return 0;
        }
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            if (isHanzi(text.charAt(i))) {
                count++;
            }
        }
        return count;
    }

    private static boolean isHanzi(char c) {
        return (c >= '\u4e00' && c <= '\u9fff') || (c >= '\u3400' && c <= '\u4dbf');
    }

    /** 去行首标记 + 去加粗 + 收空格。 */
    private static String stripLine(String line) {
        String text = line == null ? "" : line.strip();
        while (!text.isEmpty() && isLineMarker(text.charAt(0))) {
            text = text.substring(1).stripLeading();
        }
        text = text.replace("**", "").replace("__", "");
        return text.strip();
    }

    private static boolean isLineMarker(char c) {
        return c == '#' || c == '>' || c == '-' || c == '*' || c == '•' || c == '·' || c == '+';
    }

    /** 中文与中文之间直接拼；两侧都是 ASCII 字母/数字时补一个空格（避免 "PDF2024" 这种粘连）。 */
    private static boolean needsSpace(char previous, char next) {
        return isAsciiWord(previous) && isAsciiWord(next);
    }

    private static boolean isAsciiWord(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9');
    }
}
