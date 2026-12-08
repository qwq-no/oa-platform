package com.example.oa.business.kb.support;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * RRF（Reciprocal Rank Fusion）融合（B49）。
 * <p>
 * {@code score(doc) = Σ 1/(k + rank_i)}，{@code k=60} 取论文默认值。
 * 选 RRF 而不是"归一化分数加权和"的原因：BM25 分与余弦分**量纲完全不同**
 * （前者无上界、后者 ∈[-1,1]），任何 min-max 归一化都依赖当次候选集的极值，
 * 换一批候选分数就整体漂移；RRF 只用名次，天然免疫量纲。
 * <p>
 * 只错开名次的输入会被稳定裁决：同分按 chunkId 升序，保证同一 query 两次结果一致
 * （否则消融实验的数字会自己抖动）。
 */
public final class RrfFusion {

    public static final int DEFAULT_K = 60;

    private RrfFusion() {
    }

    /** 融合后的一条：chunkId + RRF 分（约 0.016–0.033，别当相似度看）。 */
    public record Hit(long chunkId, double score) {
    }

    /**
     * @param rankedLists 每路的有序 chunkId 列表（rank 从 1 开始，调用方已截断）
     */
    public static List<Hit> fuse(int k, List<List<Long>> rankedLists) {
        Map<Long, Double> scores = new LinkedHashMap<>();
        for (List<Long> ranked : rankedLists) {
            Set<Long> seen = new HashSet<>();
            int rank = 0;
            for (Long id : ranked) {
                if (id == null || !seen.add(id)) {
                    continue;
                }
                rank++;
                scores.merge(id, 1.0 / (k + rank), Double::sum);
            }
        }
        List<Hit> hits = new ArrayList<>(scores.size());
        for (Map.Entry<Long, Double> entry : scores.entrySet()) {
            hits.add(new Hit(entry.getKey(), entry.getValue()));
        }
        hits.sort(Comparator.comparingDouble(Hit::score).reversed()
                .thenComparingLong(Hit::chunkId));
        return hits;
    }

    public static List<Hit> fuse(List<List<Long>> rankedLists) {
        return fuse(DEFAULT_K, rankedLists);
    }
}
