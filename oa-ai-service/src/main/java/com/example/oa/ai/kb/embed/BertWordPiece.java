package com.example.oa.ai.kb.embed;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 最小 BERT WordPiece 分词器：只读 {@code vocab.txt}，不引 DJL / native tokenizer。
 * <p>
 * 口径按 bge-small-zh 的原始用法（与 {@code .run/spike-java} 的 spike 对齐）：
 * <ul>
 *   <li>CJK 与符号<b>逐字</b>切（中文没有空格，整句按字进词表）；</li>
 *   <li>拉丁串先小写，再贪心最长匹配；非首段加 {@code ##} 前缀（continuation）；</li>
 *   <li>整词都不在词表时退化成一个 {@code [UNK]}，**不逐字兜底**——逐字兜底会把噪声词拆成
 *       一堆常用字向量，反而污染语义；</li>
 *   <li>长度上限含 {@code [CLS]}/{@code [SEP]}，超长直接截断（bge 训练长度 512）。</li>
 * </ul>
 */
public class BertWordPiece {

    private final Map<String, Integer> vocab = new HashMap<>();
    private final int clsId;
    private final int sepId;
    private final int unkId;
    private final int maxLen;

    public BertWordPiece(Path vocabTxt, int maxLen) throws IOException {
        List<String> lines = Files.readAllLines(vocabTxt, StandardCharsets.UTF_8);
        for (int i = 0; i < lines.size(); i++) {
            vocab.put(lines.get(i).replace("\uFEFF", "").trim(), i);
        }
        this.clsId = require("[CLS]");
        this.sepId = require("[SEP]");
        this.unkId = require("[UNK]");
        this.maxLen = Math.max(2, maxLen);
    }

    private int require(String token) {
        Integer id = vocab.get(token);
        if (id == null) {
            throw new IllegalStateException("vocab 缺少必需 token: " + token);
        }
        return id;
    }

    public int maxLen() {
        return maxLen;
    }

    /** {@code [CLS] + tokens + [SEP]}，超长截断。 */
    public int[] encode(String text) {
        List<Integer> ids = new ArrayList<>();
        ids.add(clsId);
        for (String piece : basicTokenize(text)) {
            if (ids.size() >= maxLen - 1) {
                break;
            }
            for (int id : wordPiece(piece)) {
                if (ids.size() >= maxLen - 1) {
                    break;
                }
                ids.add(id);
            }
        }
        ids.add(sepId);
        int[] out = new int[ids.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = ids.get(i);
        }
        return out;
    }

    private List<String> basicTokenize(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) {
            return out;
        }
        StringBuilder latin = new StringBuilder();
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            int len = Character.charCount(cp);
            String ch = text.substring(i, i + len);
            i += len;
            if (Character.isWhitespace(cp)) {
                flush(latin, out);
            } else if (isCjk(cp) || isSymbol(cp)) {
                flush(latin, out);
                out.add(ch);
            } else {
                latin.append(ch);
            }
        }
        flush(latin, out);
        return out;
    }

    private void flush(StringBuilder latin, List<String> out) {
        if (latin.length() == 0) {
            return;
        }
        out.add(latin.toString().toLowerCase(Locale.ROOT));
        latin.setLength(0);
    }

    private static boolean isCjk(int cp) {
        return (cp >= 0x4E00 && cp <= 0x9FFF) || (cp >= 0x3400 && cp <= 0x4DBF)
                || (cp >= 0xF900 && cp <= 0xFAFF) || (cp >= 0xFF00 && cp <= 0xFFEF);
    }

    private static boolean isSymbol(int cp) {
        int t = Character.getType(cp);
        return t == Character.CONNECTOR_PUNCTUATION || t == Character.DASH_PUNCTUATION
                || t == Character.START_PUNCTUATION || t == Character.END_PUNCTUATION
                || t == Character.INITIAL_QUOTE_PUNCTUATION || t == Character.FINAL_QUOTE_PUNCTUATION
                || t == Character.OTHER_PUNCTUATION || t == Character.MATH_SYMBOL
                || t == Character.CURRENCY_SYMBOL || t == Character.MODIFIER_SYMBOL
                || t == Character.OTHER_SYMBOL;
    }

    private List<Integer> wordPiece(String word) {
        List<Integer> ids = new ArrayList<>();
        Integer whole = vocab.get(word);
        if (whole != null) {
            ids.add(whole);
            return ids;
        }
        int start = 0;
        while (start < word.length()) {
            int end = word.length();
            Integer found = null;
            while (start < end) {
                String sub = word.substring(start, end);
                Integer id = vocab.get(start > 0 ? "##" + sub : sub);
                if (id != null) {
                    found = id;
                    break;
                }
                end--;
            }
            if (found == null) {
                ids.clear();
                ids.add(unkId);
                return ids;
            }
            ids.add(found);
            start = end;
        }
        return ids;
    }
}
