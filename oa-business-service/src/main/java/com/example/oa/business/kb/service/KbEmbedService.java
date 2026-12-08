package com.example.oa.business.kb.service;

import com.example.oa.business.kb.client.KbEmbedClient;
import com.example.oa.business.kb.entity.KbChunkBrief;
import com.example.oa.business.kb.mapper.KbChunkMapper;
import com.example.oa.business.kb.support.FloatBlob;
import com.example.oa.business.kb.support.KbModelException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 导入后补向量（B49）。
 * <p>
 * 一条铁律：**embedding 失败不许让导入失败**。语料落库是主流程，向量是增强；
 * ai 服务没起时 chunks 留 {@code embedding IS NULL}，检索自动退回 BM25，
 * 下次重导入（或以后加补数脚本）就能补上。
 * <p>
 * 编码什么：{@code 章节路径 + 正文}。只用正文会让"标题里有关键词、正文里换了说法"的块
 * 在语义路里吃亏（例如标题「住宿标准」正文写「每人每晚上限」），把章节路径拼进去是在
 * 不引 query 改写的前提下最便宜的一处改进。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KbEmbedService {

    /** 章节路径与正文之间的分隔：用换行而不是空格，避免把两个语义单元粘成一个词。 */
    private static final String SEPARATOR = "\n";

    private final KbChunkMapper chunkMapper;
    private final KbEmbedClient embedClient;

    /** 当前向量版本（与 ai-service 的 {@code ai.embed.version} 对应）。 */
    public String version() {
        return embedClient.version();
    }

    public long embeddedChunks() {
        try {
            return chunkMapper.countByEmbedVersion(embedClient.version());
        } catch (Exception e) {
            return 0;
        }
    }

    /**
     * 给一篇尚未有向量的块补 vector。
     *
     * @return 补齐的块数；ai 不可用 / 模型缺失返回 0（并打 WARN），不抛异常
     */
    public int embedDoc(Long docId) {
        List<KbChunkBrief> pending;
        try {
            pending = chunkMapper.selectNeedEmbedding(docId);
        } catch (Exception e) {
            log.warn("读取待补向量的块失败（doc={}）：{}", docId, e.getMessage());
            return 0;
        }
        if (pending.isEmpty()) {
            return 0;
        }
        List<String> texts = new ArrayList<>(pending.size());
        for (KbChunkBrief brief : pending) {
            texts.add(text(brief));
        }
        KbEmbedClient.EmbedResult result;
        try {
            result = embedClient.embed(texts);
        } catch (KbModelException e) {
            log.warn("补向量失败（{}），本篇 {} 块留 NULL，检索将退回 BM25：{}",
                    e.getKind(), pending.size(), e.getMessage());
            return 0;
        }
        int embedded = 0;
        for (int i = 0; i < pending.size(); i++) {
            float[] vector = result.vectors().get(i);
            if (vector.length == 0) {
                continue;
            }
            try {
                chunkMapper.updateEmbedding(pending.get(i).getId(), FloatBlob.encode(vector),
                        result.model(), result.dim(), result.version());
                embedded++;
            } catch (Exception e) {
                log.warn("写入块 {} 向量失败：{}", pending.get(i).getId(), e.getMessage());
            }
        }
        return embedded;
    }

    private static String text(KbChunkBrief brief) {
        String heading = brief.getHeadingPath() == null ? "" : brief.getHeadingPath().trim();
        String content = brief.getContent() == null ? "" : brief.getContent();
        return heading.isEmpty() ? content : heading + SEPARATOR + content;
    }
}
