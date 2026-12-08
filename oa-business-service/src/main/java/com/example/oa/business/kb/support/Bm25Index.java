package com.example.oa.business.kb.support;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 内存 BM25 倒排（纯函数对象，构建后只读）。
 * <p>
 * 参数按设计稿定稿：{@code k1=1.2}、{@code b=0.75}，
 * IDF 用 {@code log(1 + (N-df+0.5)/(df+0.5))}（恒正，避免高频词得负分）。
 * 语料 ≤2000 块，单机暴力打分是毫秒级，不引检索中间件。
 * <p>
 * 排序必须确定：先按得分降序，分数相同按 {@code chunkId} 升序——否则同一查询两次
 * 调用的 topK 顺序会抖，评测和截图都没法复现。
 */
public final class Bm25Index {

    /** 索引里的一篇文档（就是一个切分块）。 */
    public record Doc(long chunkId, String content) {
    }

    /** 一条命中。 */
    public record Hit(long chunkId, double score) {
    }

    private static final double K1 = 1.2;
    private static final double B = 0.75;

    private final int docCount;
    private final double avgLen;
    private final Map<Long, Integer> docLen;
    private final Map<String, Map<Long, Integer>> postings;

    private Bm25Index(int docCount,
                      double avgLen,
                      Map<Long, Integer> docLen,
                      Map<String, Map<Long, Integer>> postings) {
        this.docCount = docCount;
        this.avgLen = avgLen;
        this.docLen = docLen;
        this.postings = postings;
    }

    /** 空索引（库里还没有块时用它，避免到处判 null）。 */
    public static Bm25Index empty() {
        return new Bm25Index(0, 0, Map.of(), Map.of());
    }

    public static Bm25Index build(List<Doc> docs) {
        if (docs == null || docs.isEmpty()) {
            return empty();
        }
        Map<Long, Integer> lens = new LinkedHashMap<>();
        Map<String, Map<Long, Integer>> postings = new HashMap<>();
        long total = 0;
        for (Doc doc : docs) {
            Map<String, Integer> tf = new LinkedHashMap<>();
            for (String term : ChineseTokenizer.indexTokens(doc.content())) {
                tf.merge(term, 1, Integer::sum);
            }
            lens.put(doc.chunkId(), tf.values().stream().mapToInt(Integer::intValue).sum());
            total += lens.get(doc.chunkId());
            for (Map.Entry<String, Integer> e : tf.entrySet()) {
                postings.computeIfAbsent(e.getKey(), k -> new HashMap<>())
                        .put(doc.chunkId(), e.getValue());
            }
        }
        double avg = docs.isEmpty() ? 0 : (double) total / docs.size();
        return new Bm25Index(docs.size(), avg, lens, postings);
    }

    /** 索引里的块数（用于测试与日志）。 */
    public int size() {
        return docCount;
    }

    /**
     * @param terms 已分词的查询词
     * @param topK  取前 K 条
     */
    public List<Hit> search(List<String> terms, int topK) {
        if (docCount == 0 || terms == null || terms.isEmpty() || topK <= 0) {
            return List.of();
        }
        Map<Long, Double> scores = new HashMap<>();
        for (String term : terms) {
            Map<Long, Integer> plist = postings.get(term);
            if (plist == null || plist.isEmpty()) {
                continue;
            }
            double df = plist.size();
            double idf = Math.log(1 + (docCount - df + 0.5) / (df + 0.5));
            for (Map.Entry<Long, Integer> e : plist.entrySet()) {
                long chunkId = e.getKey();
                double tf = e.getValue();
                double dl = docLen.getOrDefault(chunkId, 1);
                double denom = tf + K1 * (1 - B + B * dl / (avgLen <= 0 ? 1 : avgLen));
                scores.merge(chunkId, idf * tf * (K1 + 1) / denom, Double::sum);
            }
        }
        List<Hit> hits = new ArrayList<>(scores.size());
        for (Map.Entry<Long, Double> e : scores.entrySet()) {
            hits.add(new Hit(e.getKey(), e.getValue()));
        }
        hits.sort(Comparator.comparingDouble(Hit::score).reversed()
                .thenComparingLong(Hit::chunkId));
        return hits.size() > topK ? new ArrayList<>(hits.subList(0, topK)) : hits;
    }
}
