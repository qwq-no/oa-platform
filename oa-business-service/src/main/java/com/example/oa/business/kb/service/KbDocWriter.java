package com.example.oa.business.kb.service;

import com.example.oa.business.kb.entity.KbChunk;
import com.example.oa.business.kb.entity.KbDoc;
import com.example.oa.business.kb.mapper.KbChunkMapper;
import com.example.oa.business.kb.mapper.KbDocMapper;
import com.example.oa.business.kb.support.MarkdownChunker;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

/**
 * 单篇语料落库（一个事务一篇）。
 * <p>
 * 为什么单独一个 Bean：{@code @Transactional} 靠代理生效，放在扫描循环里自调用会被绕过，
 * 一篇写坏就整批回滚。这里一篇一个事务，某篇失败只影响它自己。
 * <p>
 * 重导入口径：{@code kb_doc} 按 {@code doc_key} 更新（软删过就复活），
 * 旧块先软删再插新块——**不做增量比对**，宁可 id 全换也不留半新半旧的块
 * （块 id 是引用编号，混着旧块等于引用指向旧内容）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KbDocWriter {

    private final KbDocMapper docMapper;
    private final KbChunkMapper chunkMapper;

    /** 一篇语料的落库入参。 */
    public record WriteCommand(String docKey,
                               String title,
                               String category,
                               LocalDate effectiveDate,
                               String version,
                               String deptScope,
                               String roleScope,
                               List<MarkdownChunker.Draft> chunks) {
    }

    @Transactional
    public Long write(WriteCommand cmd) {
        KbDoc doc = docMapper.selectByDocKey(cmd.docKey());
        if (doc == null) {
            doc = new KbDoc();
            doc.setDocKey(cmd.docKey());
            doc.setDeleted(0);
            apply(doc, cmd);
            docMapper.insert(doc);
        } else {
            apply(doc, cmd);
            doc.setDeleted(0);
            docMapper.updateById(doc);
        }

        chunkMapper.softDeleteByDocId(doc.getId());

        int seq = 1;
        for (MarkdownChunker.Draft draft : cmd.chunks()) {
            KbChunk chunk = new KbChunk();
            chunk.setDocId(doc.getId());
            chunk.setSeq(seq++);
            chunk.setHeadingPath(draft.headingPath());
            chunk.setContent(draft.content());
            chunk.setContentLen(chars(draft.content()));
            chunk.setDeleted(0);
            chunkMapper.insert(chunk);
        }
        docMapper.updateChunkCount(doc.getId(), cmd.chunks().size());
        log.info("知识库导入 {}：{} 块", cmd.docKey(), cmd.chunks().size());
        return doc.getId();
    }

    private void apply(KbDoc doc, WriteCommand cmd) {
        doc.setTitle(cmd.title());
        doc.setCategory(cmd.category() == null ? "" : cmd.category());
        doc.setEffectiveDate(cmd.effectiveDate());
        doc.setVersion(cmd.version() == null || cmd.version().isBlank() ? "v1" : cmd.version());
        doc.setDeptScope(cmd.deptScope());
        doc.setRoleScope(cmd.roleScope());
    }

    /** 字数定义与切分阈值一致：去掉空白后的长度。 */
    private static int chars(String text) {
        int n = 0;
        for (int i = 0; i < text.length(); i++) {
            if (!Character.isWhitespace(text.charAt(i))) {
                n++;
            }
        }
        return n;
    }
}
