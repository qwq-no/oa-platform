package com.example.oa.ai.kb.embed;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * WordPiece 分词口径（B49）：CJK 逐字、拉丁小写 + {@code ##} 续接、未知词退化成单个 UNK。
 * 用小词表测，不依赖 data/ 下的真词表。
 */
class BertWordPieceTest {

    private static final String VOCAB = String.join("\n",
            "[PAD]", "[UNK]", "[CLS]", "[SEP]",
            "我", "们", "出", "差", "住", "宿", "标", "准",
            "port", "of", "load", "##ing", "beijing", ",");

    @TempDir
    Path tmp;

    private BertWordPiece tokenizer(int maxLen) throws IOException {
        Path vocab = tmp.resolve("vocab.txt");
        Files.writeString(vocab, VOCAB, StandardCharsets.UTF_8);
        return new BertWordPiece(vocab, maxLen);
    }

    @Test
    void cjk按字切分并加上CLS与SEP() throws IOException {
        BertWordPiece tok = tokenizer(32);
        int[] ids = tok.encode("我们出差");
        // [CLS] 我 们 出 差 [SEP]
        assertArrayEquals(new int[]{2, 4, 5, 6, 7, 3}, ids);
    }

    @Test
    void 拉丁串小写并用双井号续接() throws IOException {
        BertWordPiece tok = tokenizer(32);
        int[] ids = tok.encode("Loading");
        // [CLS] load ##ing [SEP]
        assertArrayEquals(new int[]{2, 14, 15, 3}, ids);
    }

    @Test
    void 整词命中时不拆() throws IOException {
        BertWordPiece tok = tokenizer(32);
        int[] ids = tok.encode("port of load");
        assertArrayEquals(new int[]{2, 12, 13, 14, 3}, ids);
    }

    @Test
    void 未知词退化成单个UNK而不是逐字兜底() throws IOException {
        BertWordPiece tok = tokenizer(32);
        // 标点 "," 在词表里；"住" 在词表里；"x" 不在 → 一个 UNK
        int[] ids = tok.encode("住x宿");
        assertArrayEquals(new int[]{2, 8, 1, 9, 3}, ids);
    }

    @Test
    void 超长输入按maxLen截断() throws IOException {
        BertWordPiece tok = tokenizer(4);
        int[] ids = tok.encode("我们出差住宿标准");
        // maxLen=4 → [CLS] 我 们 [SEP]，正文只放得下 2 个
        assertEquals(4, ids.length);
        assertArrayEquals(new int[]{2, 4, 5, 3}, ids);
    }

    @Test
    void 词表缺必需token时直接失败() throws IOException {
        Path vocab = tmp.resolve("bad-vocab.txt");
        Files.writeString(vocab, "我\n们\n", StandardCharsets.UTF_8);
        assertThrows(IllegalStateException.class, () -> new BertWordPiece(vocab, 16));
    }
}
