package com.example.oa.business.kb.controller;

import com.example.oa.business.kb.dto.KbAskRequest;
import com.example.oa.business.kb.dto.KbSearchRequest;
import com.example.oa.business.kb.service.KbAskService;
import com.example.oa.business.kb.service.KbImportService;
import com.example.oa.business.kb.service.KbIndexService;
import com.example.oa.business.kb.support.RetrievalMode;
import com.example.oa.business.kb.vo.KbChunkDetailVO;
import com.example.oa.business.kb.vo.KbImportResultVO;
import com.example.oa.business.kb.vo.KbSearchResultVO;
import com.example.oa.common.annotation.OperationLog;
import com.example.oa.common.annotation.RequirePermission;
import com.example.oa.common.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 知识库：检索、语料导入、问答、单块原文（HTTP 层只管入参与 Result 包装）。
 * <p>
 * 接口的权限各不相同：
 * <ul>
 *   <li>{@code /search}、{@code /ask}、{@code /chunk/{id}}：{@code kb:ask}（全员）——
 *       问答与看原文都不写业务数据，属于只读能力；</li>
 *   <li>{@code /import}：{@code kb:manage}（仅管理员）——语料导入是运维动作。</li>
 * </ul>
 * {@code /ask} 的两种返回形态（JSON / SSE）由入参 {@code stream} 决定，
 * 所以返回类型是 {@code Object}：SSE 不能包在 {@code Result} 里。
 */
@RestController
@RequestMapping("/kb")
@RequiredArgsConstructor
public class KbController {

    private final KbIndexService indexService;
    private final KbImportService importService;
    private final KbAskService askService;

    /** 默认检索模式（hybrid / bm25 / vector），消融时由入参覆盖。 */
    @Value("${kb.retrieval.mode:hybrid}")
    private String defaultMode;

    /**
     * 检索。空查询返回空数组（200），不报错。
     * <p>
     * B49 起默认走混合召回；向量不可用会**自动退回 BM25** 并在响应里给出 {@code warning}，
     * 所以老调用方不需要改。
     */
    @PostMapping("/search")
    @RequirePermission("kb:ask")
    public Result<KbSearchResultVO> search(@RequestBody(required = false) KbSearchRequest request) {
        KbSearchRequest req = request == null ? new KbSearchRequest() : request;
        RetrievalMode mode = RetrievalMode.parse(req.getMode(), RetrievalMode.parse(defaultMode, RetrievalMode.HYBRID));
        return Result.success(indexService.search(req.getQuery(), req.getTopK(), mode));
    }

    /** 扫描 data/kb 重导入。单篇失败不影响其它篇，失败逐条返回。 */
    @PostMapping("/import")
    @RequirePermission("kb:manage")
    public Result<KbImportResultVO> importAll() {
        return Result.success(importService.importAll());
    }

    /**
     * 单块原文（B49，来源卡片展开用）：{@code deleted=1} 或不存在 → 404。
     * 这里刻意用 404 而不是 200+空：前端要区分"没有这一段"与"有权限但内容为空"。
     */
    @GetMapping("/chunk/{id}")
    @RequirePermission("kb:ask")
    public ResponseEntity<Result<KbChunkDetailVO>> chunk(@PathVariable("id") Long id) {
        KbChunkDetailVO detail = indexService.chunkDetail(id);
        if (detail == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Result.error("块不存在或已删除"));
        }
        return ResponseEntity.ok(Result.success(detail));
    }

    /**
     * 问答（B48）：召回 → 判定 → 生成 → 引用校验。
     * <p>
     * 拒答与降级都返回 HTTP 200：{@code refused=true} + {@code refuseReason}。
     * 只有"没权限"（403）与"服务端崩了"（500）才不是 200。
     */
    @PostMapping("/ask")
    @RequirePermission("kb:ask")
    @OperationLog(module = "kb", action = "ask", detail = "知识库问答")
    public Object ask(@RequestBody(required = false) KbAskRequest request) {
        KbAskRequest req = request == null ? new KbAskRequest() : request;
        if (req.isStream()) {
            return askService.askStream(req);
        }
        return Result.success(askService.ask(req));
    }
}
