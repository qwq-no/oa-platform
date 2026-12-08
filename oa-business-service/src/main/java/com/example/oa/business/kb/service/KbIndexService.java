package com.example.oa.business.kb.service;

import com.example.oa.business.kb.entity.KbChunk;
import com.example.oa.business.kb.entity.KbChunkBrief;
import com.example.oa.business.kb.entity.KbDoc;
import com.example.oa.business.kb.mapper.KbChunkMapper;
import com.example.oa.business.kb.mapper.KbDocMapper;
import com.example.oa.business.kb.support.Bm25Index;
import com.example.oa.business.kb.support.ChineseTokenizer;
import com.example.oa.business.kb.support.Snippet;
import com.example.oa.business.kb.vo.KbSearchItemVO;
import com.example.oa.business.kb.vo.KbSearchResultVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 检索：内存 BM25 + 块元信息快照。
 * <p>
 * 索引只活在进程里，来源是 {@code kb_chunk WHERE deleted=0}；启动时全量建一次，
 * 导入完成后立即重建（语料量小，重建比增量维护简单且不会残留）。
 * <p>
 * 检索**不查库**：块元信息（doc 标题、章节路径、原文）在重建时一并放进快照，
 * topK 命中后直接取，避免 10 条结果打 20 次 DB。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KbIndexService {

    private static final int DEFAULT_TOP_K = 10;
    private static final int MAX_TOP_K = 50;
    private static final int SNIPPET_CHARS = 120;

    private final KbChunkMapper chunkMapper;
    private final KbDocMapper docMapper;

    private volatile Snapshot snapshot = Snapshot.empty();

    /** 索引快照：BM25 索引 + 块元信息 + 文档标题。 */
    private record Snapshot(Bm25Index index,
                            Map<Long, ChunkMeta> chunks,
                            Map<Long, String> docTitles) {

        static Snapshot empty() {
            return new Snapshot(Bm25Index.empty(), Map.of(), Map.of());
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
        snapshot = new Snapshot(Bm25Index.build(docs), chunks, titles);
        log.info("知识库索引已重建：{} 块 / {} 篇", docs.size(), titles.size());
        return docs.size();
    }

    public int indexedChunks() {
        return snapshot.index().size();
    }

    /**
     * 检索。空查询、全停用词、库为空都返回空列表（200），不报错——
     * 「没检索到」是正常结果，不是异常。
     */
    public KbSearchResultVO search(String query, Integer topK) {
        int k = topK == null ? DEFAULT_TOP_K : Math.max(1, Math.min(MAX_TOP_K, topK));
        Snapshot snap = snapshot;
        List<String> terms = ChineseTokenizer.tokens(query);
        KbSearchResultVO result = new KbSearchResultVO();
        List<KbSearchItemVO> items = new ArrayList<>();
        for (Retrieved hit : retrieve(query, k)) {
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

    /**
     * 召回原文（问答链路用）。空查询 / 全停用词 / 库为空都返回空列表，不报错。
     * <p>
     * 与 {@link #search} 共用同一个快照：一次问答只读一次 volatile，之后的所有取数都是内存操作。
     */
    public List<Retrieved> retrieve(String query, int topK) {
        int k = Math.max(1, Math.min(MAX_TOP_K, topK));
        Snapshot snap = snapshot;
        List<String> terms = ChineseTokenizer.tokens(query);
        if (terms.isEmpty()) {
            return List.of();
        }
        List<Retrieved> out = new ArrayList<>();
        for (Bm25Index.Hit hit : snap.index().search(terms, k)) {
            ChunkMeta meta = snap.chunks().get(hit.chunkId());
            if (meta == null) {
                continue;
            }
            out.add(new Retrieved(hit.chunkId(), meta.docId(),
                    snap.docTitles().getOrDefault(meta.docId(), ""), meta.headingPath(),
                    meta.content(), hit.score()));
        }
        return out;
    }

    /** 取单块原文（引用卡片展开用，48 会用到）。 */
    public KbChunk chunk(Long chunkId) {
        return chunkMapper.selectById(chunkId);
    }
}
