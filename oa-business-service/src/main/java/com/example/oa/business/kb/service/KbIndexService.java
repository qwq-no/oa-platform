package com.example.oa.business.kb.service;

import com.example.oa.business.kb.client.KbEmbedClient;
import com.example.oa.business.kb.entity.KbChunk;
import com.example.oa.business.kb.entity.KbChunkBrief;
import com.example.oa.business.kb.entity.KbChunkVector;
import com.example.oa.business.kb.entity.KbDoc;
import com.example.oa.business.kb.mapper.KbChunkMapper;
import com.example.oa.business.kb.mapper.KbDocMapper;
import com.example.oa.business.kb.support.Bm25Index;
import com.example.oa.business.kb.support.ChineseTokenizer;
import com.example.oa.business.kb.support.FloatBlob;
import com.example.oa.business.kb.support.KbModelException;
import com.example.oa.business.kb.support.RetrievalMode;
import com.example.oa.business.kb.support.RrfFusion;
import com.example.oa.business.kb.support.Snippet;
import com.example.oa.business.kb.support.VectorMath;
import com.example.oa.business.kb.vo.KbChunkDetailVO;
import com.example.oa.business.kb.vo.KbSearchItemVO;
import com.example.oa.business.kb.vo.KbSearchResultVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * 检索：内存 BM25 + 内存向量（B49 起两路 + RRF 融合）。
 * <p>
 * 索引只活在进程里，来源是 {@code kb_chunk WHERE deleted=0}；启动时全量建一次，
 * 导入完成后立即重建（178 块，内存压力可忽略，重建比增量维护简单且不会残留）。
 * <p>
 * 检索**不查库**：块元信息（doc 标题、章节路径、原文）与向量都在重建时放进快照，
 * topK 命中后直接取；只有"查询文本编码"会打一次 ai-service（约 10ms）。
 * <p>
 * 三条降级口径（本批验收点）：
 * <ol>
 *   <li>ai-service 没起 / 模型没下 / 向量没补 → <b>自动只走 BM25</b>，日志 WARN，接口 200；</li>
 *   <li>{@code VECTOR} 模式在同样情况下返回空列表，不偷偷换成词法（否则消融 B 组就假了）；</li>
 *   <li>向量只比对 {@code embed_version} 与配置一致的块，换模型后的老向量不参与打分。</li>
 * </ol>
 */
@Slf4j
@Service
public class KbIndexService {

    private static final int DEFAULT_TOP_K = 10;
    private static final int MAX_TOP_K = 50;
    private static final int SNIPPET_CHARS = 120;
    /** 融合前每路取多少：50 足够覆盖 178 块的 top 区，再大只是多做无用点积。 */
    private static final int RRF_POOL = 50;

    private final KbChunkMapper chunkMapper;
    private final KbDocMapper docMapper;
    private final KbEmbedClient embedClient;
    private final int rrfK;
    private final String embedVersion;

    private volatile Snapshot snapshot = Snapshot.empty();
    /** 向量失败只 WARN 一次，避免每问一条日志把 ai 掉线的噪声刷满。 */
    private volatile boolean vectorWarned;

    public KbIndexService(KbChunkMapper chunkMapper,
                          KbDocMapper docMapper,
                          KbEmbedClient embedClient,
                          @Value("${kb.retrieval.rrf-k:60}") int rrfK,
                          @Value("${kb.retrieval.embed-version:v1}") String embedVersion) {
        this.chunkMapper = chunkMapper;
        this.docMapper = docMapper;
        this.embedClient = embedClient;
        this.rrfK = rrfK;
        this.embedVersion = embedVersion;
    }

    /** 索引快照：BM25 索引 + 块元信息 + 文档标题 + 向量。 */
    private record Snapshot(Bm25Index index,
                            Map<Long, ChunkMeta> chunks,
                            Map<Long, String> docTitles,
                            Map<Long, float[]> vectors) {

        static Snapshot empty() {
            return new Snapshot(Bm25Index.empty(), Map.of(), Map.of(), Map.of());
        }
    }

    private record ChunkMeta(long docId, String headingPath, String content) {
    }

    /**
     * 一条召回结果（B48 起的内部契约）：检索只要摘要，问答要原文与文档标题，
     * 两者都从同一个快照取，避免问答再按 chunkId 打一次 DB。
     */
    public record Retrieved(long chunkId, long docId, String docTitle, String headingPath,
                            String content, double score) {
    }

    /** 一次检索的结果：命中 + 实际模式 + 向量是否可用（消融与排障都要看）。 */
    public record Outcome(List<Retrieved> hits, RetrievalMode mode, boolean vectorUsed, String warning) {
    }

    /** 启动时建索引；库没起来也不该让应用启动失败（检索时退化为空结果）。 */
    @EventListener(ApplicationReadyEvent.class)
    public void warmUp() {
        try {
            rebuild();
        } catch (Exception e) {
            log.warn("知识库索引启动构建失败，检索将返回空结果：{}", e.getMessage());
        }
    }

    /** 全量重建（导入完成后调用）。 */
    public synchronized int rebuild() {
        List<KbChunkBrief> briefs = chunkMapper.selectAllForIndex();
        List<Bm25Index.Doc> docs = new ArrayList<>(briefs.size());
        Map<Long, ChunkMeta> chunks = new HashMap<>(briefs.size() * 2);
        for (KbChunkBrief brief : briefs) {
            docs.add(new Bm25Index.Doc(brief.getId(), brief.getContent()));
            chunks.put(brief.getId(), new ChunkMeta(
                    brief.getDocId() == null ? 0L : brief.getDocId(),
                    brief.getHeadingPath(),
                    brief.getContent()));
        }
        Map<Long, String> titles = new HashMap<>();
        for (KbDoc doc : docMapper.selectAllAlive()) {
            titles.put(doc.getId(), doc.getTitle());
        }
        Map<Long, float[]> vectors = loadVectors(chunks.keySet());
        snapshot = new Snapshot(Bm25Index.build(docs), chunks, titles, vectors);
        log.info("知识库索引已重建：{} 块 / {} 篇 / {} 条向量（版本 {}）",
                docs.size(), titles.size(), vectors.size(), embedVersion);
        return docs.size();
    }

    /** 只收同版本向量；坏 blob 单条跳过（一条脏数据不该让整个索引起不来）。 */
    private Map<Long, float[]> loadVectors(java.util.Set<Long> aliveIds) {
        List<KbChunkVector> rows;
        try {
            rows = chunkMapper.selectAllVectors();
        } catch (Exception e) {
            log.warn("加载向量失败，本轮只走词法：{}", e.getMessage());
            return Map.of();
        }
        int[] stats = new int[2];
        Map<Long, float[]> vectors = decodeVectors(rows, aliveIds, embedVersion, stats);
        if (stats[1] > 0) {
            log.info("向量加载：{} 条采用 / {} 条跳过（版本不符或 blob 非法）", vectors.size(), stats[1]);
        }
        return vectors;
    }

    /**
     * 版本过滤 + blob 解码（纯函数，单测直接打它）。
     *
     * @param stats 出参：[0] 采用数，[1] 跳过数
     */
    static Map<Long, float[]> decodeVectors(List<KbChunkVector> rows, java.util.Set<Long> aliveIds,
                                            String version, int[] stats) {
        Map<Long, float[]> vectors = new HashMap<>(rows.size() * 2);
        for (KbChunkVector row : rows) {
            if (!version.equals(row.getEmbedVersion()) || !aliveIds.contains(row.getId())) {
                stats[1]++;
                continue;
            }
            try {
                float[] vector = FloatBlob.decode(row.getEmbedding());
                if (vector.length > 0 && !VectorMath.isZero(vector)) {
                    vectors.put(row.getId(), vector);
                    stats[0]++;
                } else {
                    stats[1]++;
                }
            } catch (IllegalArgumentException e) {
                stats[1]++;
            }
        }
        return vectors;
    }

    public int indexedChunks() {
        return snapshot.index().size();
    }

    public int vectorCount() {
        return snapshot.vectors().size();
    }

    /**
     * 词法检索（B47 口径，保留给老调用方与对照）。
     * 空查询、全停用词、库为空都返回空列表（200），不报错。
     */
    public KbSearchResultVO search(String query, Integer topK) {
        return search(query, topK, RetrievalMode.BM25);
    }

    public KbSearchResultVO search(String query, Integer topK, RetrievalMode mode) {
        RetrievalMode effective = mode == null ? RetrievalMode.HYBRID : mode;
        int k = topK == null ? DEFAULT_TOP_K : Math.max(1, Math.min(MAX_TOP_K, topK));
        List<String> terms = ChineseTokenizer.tokens(query);
        Outcome outcome = retrieval(query, k, effective);
        KbSearchResultVO result = new KbSearchResultVO();
        result.setMode(outcome.mode().name().toLowerCase(java.util.Locale.ROOT));
        result.setVectorUsed(outcome.vectorUsed());
        result.setWarning(outcome.warning());
        List<KbSearchItemVO> items = new ArrayList<>();
        for (Retrieved hit : outcome.hits()) {
            KbSearchItemVO item = new KbSearchItemVO();
            item.setChunkId(hit.chunkId());
            item.setDocId(hit.docId());
            item.setDocTitle(hit.docTitle());
            item.setHeadingPath(hit.headingPath());
            item.setScore(Math.round(hit.score() * 1000d) / 1000d);
            item.setSnippet(Snippet.of(hit.content(), terms, SNIPPET_CHARS));
            items.add(item);
        }
        result.setItems(items);
        return result;
    }

    /** 召回原文（问答链路用）。按配置的模式走，默认 hybrid。 */
    public List<Retrieved> retrieve(String query, int topK) {
        return retrieve(query, topK, RetrievalMode.HYBRID);
    }

    public List<Retrieved> retrieve(String query, int topK, RetrievalMode mode) {
        return retrieval(query, topK, mode == null ? RetrievalMode.HYBRID : mode).hits();
    }

    private Outcome retrieval(String query, int k, RetrievalMode mode) {
        Snapshot snap = snapshot;
        List<String> terms = ChineseTokenizer.tokens(query);
        if (terms.isEmpty()) {
            return new Outcome(List.of(), mode, mode != RetrievalMode.BM25 && !snap.vectors().isEmpty(), null);
        }
        if (mode == RetrievalMode.BM25) {
            return new Outcome(lexical(snap, query, terms, k), RetrievalMode.BM25, false, null);
        }
        if (snap.vectors().isEmpty()) {
            String warning = "库里没有可用向量（版本 " + embedVersion + "），已回退为 BM25";
            warnVectorOnce(warning);
            return mode == RetrievalMode.VECTOR
                    ? new Outcome(List.of(), RetrievalMode.VECTOR, false, warning)
                    : new Outcome(lexical(snap, query, terms, k), RetrievalMode.BM25, false, warning);
        }
        float[] queryVector;
        try {
            queryVector = embedClient.embedOne(query);
        } catch (KbModelException e) {
            String warning = "查询编码失败（" + e.getKind() + "），已回退为 BM25：" + e.getMessage();
            warnVectorOnce(warning);
            return mode == RetrievalMode.VECTOR
                    ? new Outcome(List.of(), RetrievalMode.VECTOR, false, warning)
                    : new Outcome(lexical(snap, query, terms, k), RetrievalMode.BM25, false, warning);
        }
        if (queryVector.length == 0) {
            return new Outcome(List.of(), RetrievalMode.VECTOR, false, "查询为空，无向量");
        }
        vectorWarned = false;
        if (mode == RetrievalMode.VECTOR) {
            return new Outcome(vector(snap, queryVector, k), RetrievalMode.VECTOR, true, null);
        }

        // HYBRID：两路各取 RRF_POOL，融合后取 k
        List<Long> lexicalIds = new ArrayList<>();
        for (Retrieved hit : lexical(snap, query, terms, RRF_POOL)) {
            lexicalIds.add(hit.chunkId());
        }
        List<Long> vectorIds = new ArrayList<>();
        for (Retrieved hit : vector(snap, queryVector, RRF_POOL)) {
            vectorIds.add(hit.chunkId());
        }
        List<RrfFusion.Hit> fused = RrfFusion.fuse(rrfK, List.of(lexicalIds, vectorIds));
        List<Retrieved> hits = new ArrayList<>();
        for (RrfFusion.Hit hit : fused) {
            if (hits.size() >= k) {
                break;
            }
            Retrieved meta = toRetrieved(snap, hit.chunkId(), hit.score());
            if (meta != null) {
                hits.add(meta);
            }
        }
        return new Outcome(hits, RetrievalMode.HYBRID, true, null);
    }

    private void warnVectorOnce(String message) {
        if (vectorWarned) {
            return;
        }
        vectorWarned = true;
        log.warn("向量那一路不可用：{}", message);
    }

    private List<Retrieved> lexical(Snapshot snap, String query, List<String> terms, int k) {
        List<Retrieved> out = new ArrayList<>();
        for (Bm25Index.Hit hit : snap.index().search(terms, k)) {
            Retrieved meta = toRetrieved(snap, hit.chunkId(), hit.score());
            if (meta != null) {
                out.add(meta);
            }
        }
        return out;
    }

    /** 余弦检索：向量已归一化 → 点积即余弦。用容量为 k 的小顶堆，避免全量排序。 */
    private List<Retrieved> vector(Snapshot snap, float[] queryVector, int k) {
        PriorityQueue<Map.Entry<Long, float[]>> heap = new PriorityQueue<>(
                Comparator.comparingDouble((Map.Entry<Long, float[]> e) -> VectorMath.dot(queryVector, e.getValue())));
        for (Map.Entry<Long, float[]> entry : snap.vectors().entrySet()) {
            if (!snap.chunks().containsKey(entry.getKey())) {
                continue;
            }
            heap.offer(entry);
            if (heap.size() > k) {
                heap.poll();
            }
        }
        List<Map.Entry<Long, float[]>> kept = new ArrayList<>(heap);
        kept.sort(Comparator
                .comparingDouble((Map.Entry<Long, float[]> e) -> VectorMath.dot(queryVector, e.getValue()))
                .reversed()
                .thenComparingLong(Map.Entry::getKey));
        List<Retrieved> out = new ArrayList<>(kept.size());
        for (Map.Entry<Long, float[]> entry : kept) {
            Retrieved meta = toRetrieved(snap, entry.getKey(), VectorMath.dot(queryVector, entry.getValue()));
            if (meta != null) {
                out.add(meta);
            }
        }
        return out;
    }

    private Retrieved toRetrieved(Snapshot snap, long chunkId, double score) {
        ChunkMeta meta = snap.chunks().get(chunkId);
        if (meta == null) {
            return null;
        }
        return new Retrieved(chunkId, meta.docId(),
                snap.docTitles().getOrDefault(meta.docId(), ""), meta.headingPath(),
                meta.content(), score);
    }

    /** 取单块原文（引用卡片展开用）。已软删或不存在返回 null，由接口层转 404。 */
    public KbChunkDetailVO chunkDetail(Long chunkId) {
        if (chunkId == null) {
            return null;
        }
        KbChunk chunk = chunkMapper.selectById(chunkId);
        if (chunk == null || (chunk.getDeleted() != null && chunk.getDeleted() == 1)) {
            return null;
        }
        KbChunkDetailVO vo = new KbChunkDetailVO();
        vo.setChunkId(chunk.getId());
        vo.setDocId(chunk.getDocId());
        vo.setHeadingPath(chunk.getHeadingPath());
        vo.setContent(chunk.getContent());
        KbDoc doc = chunk.getDocId() == null ? null : docMapper.selectById(chunk.getDocId());
        vo.setDocTitle(doc == null ? "" : doc.getTitle());
        return vo;
    }

    /** 已软删的块走 {@link #chunkDetail} 的返回也是 null；保留老的实体查询给内部使用。 */
    public KbChunk chunk(Long chunkId) {
        return chunkMapper.selectById(chunkId);
    }
}
