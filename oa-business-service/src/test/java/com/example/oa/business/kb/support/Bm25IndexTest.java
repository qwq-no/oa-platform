package com.example.oa.business.kb.support;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * BM25 打分与检索确定性（B47 第八节）。
 * <p>
 * 断言的分数关系而不是具体数值：BM25 的绝对值随语料变，钉死数值只会变成脆测试。
 */
class Bm25IndexTest {

    private static List<String> terms(String query) {
        return ChineseTokenizer.tokens(query);
    }

    @Test
    void 关键词查询把含该词的块排第一() {
        Bm25Index index = Bm25Index.build(List.of(
                new Bm25Index.Doc(1, "住宿费超出标准的部分不予报销。"),
                new Bm25Index.Doc(2, "城际交通优先选择高铁二等座。"),
                new Bm25Index.Doc(3, "请假须提前一天提交申请。")));

        List<Bm25Index.Hit> hits = index.search(terms("住宿超标怎么办"), 3);

        assertThat(hits).isNotEmpty();
        assertThat(hits.get(0).chunkId()).isEqualTo(1);
    }

    @Test
    void 两个词都命中高于只命中一个() {
        Bm25Index index = Bm25Index.build(List.of(
                new Bm25Index.Doc(1, "住宿费超出标准的部分不予报销。"),
                new Bm25Index.Doc(2, "住宿超标的部分由个人承担。"),
                new Bm25Index.Doc(3, "城际交通优先选择高铁二等座。")));

        List<Bm25Index.Hit> hits = index.search(terms("住宿超标"), 3);

        assertThat(hits).hasSize(2);
        assertThat(hits.get(0).chunkId()).isEqualTo(2);
        assertThat(hits.get(0).score()).isGreaterThan(hits.get(1).score());
    }

    @Test
    void 空查询与纯停用词返回空() {
        Bm25Index index = Bm25Index.build(List.of(
                new Bm25Index.Doc(1, "住宿费超出标准的部分不予报销。")));

        assertThat(terms("")).isEmpty();
        assertThat(index.search(terms(""), 5)).isEmpty();
        assertThat(index.search(terms("的了吗呢"), 5)).isEmpty();
        assertThat(Bm25Index.empty().search(terms("住宿"), 5)).isEmpty();
    }

    @Test
    void 分数相同按块id升序_结果确定() {
        Bm25Index index = Bm25Index.build(List.of(
                new Bm25Index.Doc(7, "住宿标准按城市分级执行。"),
                new Bm25Index.Doc(3, "住宿标准按城市分级执行。"),
                new Bm25Index.Doc(5, "住宿标准按城市分级执行。")));

        List<Bm25Index.Hit> hits = index.search(terms("住宿标准"), 3);

        assertThat(hits).extracting(Bm25Index.Hit::chunkId).containsExactly(3L, 5L, 7L);
        assertThat(hits.get(0).score()).isEqualTo(hits.get(2).score());
    }

    @Test
    void topK上限生效且按得分降序() {
        Bm25Index index = Bm25Index.build(List.of(
                new Bm25Index.Doc(1, "住宿标准 住宿 住宿 住宿。"),
                new Bm25Index.Doc(2, "住宿标准。"),
                new Bm25Index.Doc(3, "住宿。")));

        List<Bm25Index.Hit> hits = index.search(terms("住宿"), 2);

        assertThat(hits).hasSize(2);
        assertThat(hits.get(0).score()).isGreaterThanOrEqualTo(hits.get(1).score());
    }

    @Test
    void 分词去停用词与单字_但全单字时保留() {
        assertThat(ChineseTokenizer.tokens("住宿超标")).containsExactly("住宿", "超标");
        // 建索引走 INDEX 模式，会额外切出子词：「住宿费」里也能查出「住宿」
        assertThat(ChineseTokenizer.indexTokens("住宿费超出标准")).contains("住宿");

        // 全是单字（如查"章"）时不能过滤成空，否则和"库里没有"没法区分
        assertThat(ChineseTokenizer.tokens("章")).containsExactly("章");
        assertThat(ChineseTokenizer.tokens("  ")).isEmpty();
    }
}
