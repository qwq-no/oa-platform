package com.example.oa.business.kb.support;

import com.huaban.analysis.jieba.JiebaSegmenter;
import com.huaban.analysis.jieba.SegToken;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 中文分词（jieba 纯 Java 版，无 native 依赖）。
 *
 * <p>两种模式必须区分，否则查询词和库里词的粒度对不上，召回会莫名其妙地低：
 * <ul>
 *   <li>{@link #indexTokens}（建索引用 {@code INDEX} 模式）：会额外切出子词，
 *       「住宿费」同时出「住宿 / 住宿费 / 费」，这样查「住宿」也能命中；</li>
 *   <li>{@link #tokens}（查询用 {@code SEARCH} 模式）：按最合理的粒度切，噪声更少。</li>
 * </ul>
 *
 * <p>词形统一：转小写、只留「汉字 / 字母 / 数字」、去停用词、去单字。
 * 单字过滤有个例外：整句切完只剩单字时保留（否则「章」这种单字查询直接空结果，
 * 而空结果和「库里没有」在接口上是同一个表现，很难查）。
 */
public final class ChineseTokenizer {

    private static final Pattern KEEP = Pattern.compile("^[0-9a-z\\u4e00-\\u9fa5]+$");

    /** 小停用词表：只收高频虚词，宁可少收也别把有意义的词滤掉。 */
    private static final Set<String> STOPWORDS = Set.of(
            "的", "了", "是", "在", "和", "与", "及", "或", "有", "为", "对", "上", "下", "中", "里",
            "我", "你", "他", "她", "它", "我们", "你们", "他们", "这", "那", "这个", "那个", "这些", "那些",
            "个", "什么", "怎么", "怎样", "如何", "为什么", "哪", "哪些", "多少", "几",
            "吗", "呢", "吧", "啊", "呀", "哦", "嘛",
            "要", "会", "能", "可以", "应该", "需要", "得", "被", "把", "让", "从", "到", "就", "都",
            "也", "还", "又", "很", "更", "最", "不", "没有", "无", "一个", "一下", "一些", "以及", "等",
            "请", "问", "如果", "但是", "因为", "所以", "然后", "而且", "并且", "或者");

    private static final JiebaSegmenter SEGMENTER = new JiebaSegmenter();

    private ChineseTokenizer() {
    }

    /** 查询分词（SEARCH 模式）。 */
    public static List<String> tokens(String text) {
        return segment(text, JiebaSegmenter.SegMode.SEARCH);
    }

    /** 建索引分词（INDEX 模式，多出子词以提升召回）。 */
    public static List<String> indexTokens(String text) {
        return segment(text, JiebaSegmenter.SegMode.INDEX);
    }

    private static List<String> segment(String text, JiebaSegmenter.SegMode mode) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        List<String> all = new ArrayList<>();
        for (SegToken token : SEGMENTER.process(text, mode)) {
            String word = token.word == null ? "" : token.word.strip().toLowerCase(Locale.ROOT);
            if (word.isEmpty() || !KEEP.matcher(word).matches() || STOPWORDS.contains(word)) {
                continue;
            }
            all.add(word);
        }
        List<String> withoutSingle = new ArrayList<>();
        for (String word : all) {
            if (word.length() > 1) {
                withoutSingle.add(word);
            }
        }
        return withoutSingle.isEmpty() ? all : withoutSingle;
    }
}
