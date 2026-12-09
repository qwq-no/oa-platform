package com.example.oa.business.kb.support;

import java.util.regex.Pattern;

/**
 * 思考区去噪（B54）。
 * <p>
 * 现象（用户 12-08 验收 `51`/`53` 时的截图）：`51` 只丢了"开头那句"提示词复述，
 * 可模型<b>思考中途</b>还在念格式约束——"字数≤120。最多2处依据[1]。"、"字数统计：约90字。可以。注意不要Markdown。"
 * 这些句子不以关键词开头，按"只丢首句"的规则全都漏了出去。
 * <p>
 * 本版改成<b>按句过滤</b>：按 {@code 。！？\n} 切句，逐句用正则判，命中噪声特征就丢该句，
 * 其余原文保留。四类特征见 {@link #NOISE}。
 * <p>
 * 两条与流式有关的约束：
 * <ul>
 *   <li><b>攒齐整句再判</b>：句末标点没到之前不往外发，否则半句里的"字数"还没来得及看见就已经显示出去了；</li>
 *   <li><b>过滤后不足 {@link #MIN_SHOWN} 字就整段不展示</b>：与其给用户一堆被切碎的残句，不如什么都不显示。
 *       流式下用"攒够 20 字才放行"实现——不足 20 字时一个字都不发，天然满足"整段不展示"。</li>
 * </ul>
 * 过滤只作用于<b>透传</b>：不改模型实际输出，也不影响 usage 统计（token 照旧计费）。
 */
public final class ReasoningFilter {

    /** 过滤后不足这么多字，整段不展示。 */
    public static final int MIN_SHOWN = 20;

    /** 没有句末标点的极端情况：攒到这么长就按整句判，避免思考区长时间空白。 */
    static final int SENTENCE_CAP = 240;

    /** 连续空白（含全角空格）合并成一个半角空格。 */
    private static final Pattern SPACES = Pattern.compile("[\\s\\u3000]+");

    /** 透传块开头的孤儿标点（丢上一句留下的冒号/逗号）。 */
    private static final Pattern LEADING_PUNCT = Pattern.compile("^[:：,，;；、]+");

    /**
     * 噪声特征，四类（任务书 54 §二.2）。大小写不敏感，因为模型会写 Markdown / markdown。
     * <p>
     * 与任务书表格的三处扩展/收窄（都写了单测）：
     * <ul>
     *   <li>收窄：{@code 不超过} → {@code 不超过\s*\d+\s*字}、{@code 控制在} → {@code 控制在\s*\d+\s*字}——
     *       材料里"不超过2000元由直属主管审批"是实质内容，不能丢；</li>
     *   <li>扩展（实测截图里模型真写了）：{@code 汉字}、{@code 数一下}、{@code 加标点}，
     *       如"数一下汉字约80。""加标点约100。"——同属字数自查，表格只列了"字数"漏掉了这些说法。</li>
     * </ul>
     */
    private static final Pattern NOISE = Pattern.compile(String.join("|",
            // 字数/长度（"数一下汉字约80""加标点约100"都是实测里模型真写出来的自查句）
            "字数", "汉字", "数一下", "加标点", "控制篇幅", "不超过\\s*\\d+\\s*字", "≤\\s*\\d+",
            "\\d+\\s*字", "控制在\\s*\\d+\\s*字",
            // 格式
            "markdown", "json", "一段话", "分段", "短句", "标题", "加粗",
            // 依据/引用
            "依据\\s*\\[", "处依据", "引用\\s*\\[", "最多\\s*\\d+\\s*处",
            // 自检口吻（^ 开头的几条是实测里只剩"符合。""可以。"半句时的兜底）
            "字数统计", "符合要求", "这样可以", "检查一下",
            "直接正文", "复述", "^可以[。！]?$", "^符合", "^好[。！]?$"),
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private final StringBuilder held = new StringBuilder();
    private final StringBuilder out = new StringBuilder();

    private int droppedSentences;
    private int droppedChars;
    private int keptChars;

    /**
     * 喂入一个 reasoning delta，返回<b>可以透传</b>的文本；没有新内容可发时返回空串（调用方不要发空事件）。
     */
    public String feed(String delta) {
        if (delta == null || delta.isEmpty()) {
            return "";
        }
        held.append(delta);
        drainCompleteSentences();
        return take();
    }

    /** 思考结束时调用：把残余当最后一句判一次，再放行已攒够的内容。 */
    public String flush() {
        judgeHeld();
        return take();
    }

    /** 被丢弃的句数（日志用）。 */
    public int droppedSentences() {
        return droppedSentences;
    }

    /** 被丢弃的字数（日志用）。 */
    public int droppedChars() {
        return droppedChars;
    }

    /** 过滤后剩余的可展示字数（日志用）；不足 {@link #MIN_SHOWN} 时前端一个字都看不到。 */
    public int keptChars() {
        return keptChars;
    }

    /** 过滤后剩余不足 {@link #MIN_SHOWN} 字 → 整段不展示。 */
    public boolean suppressed() {
        return keptChars < MIN_SHOWN;
    }

    /** 不做去噪，只切句 + 判噪（单测用）。 */
    static boolean isNoise(String sentence) {
        return sentence != null && !sentence.isEmpty() && NOISE.matcher(sentence).find();
    }

    // ---------------------------------------------------------------- 内部

    private void drainCompleteSentences() {
        int start = 0;
        for (int i = 0; i < held.length(); i++) {
            char c = held.charAt(i);
            if (c == '。' || c == '！' || c == '？' || c == '\n') {
                keepOrDrop(held.substring(start, i + 1));
                start = i + 1;
            }
        }
        if (held.length() - start > SENTENCE_CAP) {
            keepOrDrop(held.substring(start, start + SENTENCE_CAP));
            start += SENTENCE_CAP;
        }
        held.delete(0, start);
    }

    private void judgeHeld() {
        if (held.length() == 0) {
            return;
        }
        String tail = held.toString();
        held.setLength(0);
        keepOrDrop(tail);
    }

    private void keepOrDrop(String sentence) {
        if (isNoise(sentence)) {
            droppedSentences++;
            droppedChars += countChars(sentence);
            return;
        }
        keptChars += countChars(sentence);
        out.append(sentence);
    }

    /** 攒够 {@link #MIN_SHOWN} 字才放行；放行时合并连续空白。 */
    private String take() {
        if (keptChars < MIN_SHOWN || out.length() == 0) {
            return "";
        }
        String text = SPACES.matcher(out.toString()).replaceAll(" ").strip();
        // 丢句之后常留下孤儿标点（"Answer: <中文>。"里前一句被丢，剩下以 ":" 开头），清掉
        text = LEADING_PUNCT.matcher(text).replaceFirst("").stripLeading();
        out.setLength(0);
        return text.isBlank() ? "" : text;
    }

    /** 字数口径：不计空白，避免全角空格把"剩余字数"撑过阈值。 */
    private static int countChars(String text) {
        int n = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (!Character.isWhitespace(c) && c != '\u3000') {
                n++;
            }
        }
        return n;
    }
}
