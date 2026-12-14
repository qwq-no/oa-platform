package com.example.oa.business.kb.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.example.oa.business.kb.dto.KbAskRequest;
import com.example.oa.business.kb.dto.KbSearchRequest;
import com.example.oa.business.kb.service.KbAskService;
import com.example.oa.business.kb.service.KbImportService;
import com.example.oa.business.kb.service.KbIndexService;
import com.example.oa.business.kb.service.KbManageService;
import com.example.oa.business.kb.support.RetrievalMode;
import com.example.oa.business.kb.vo.KbChunkDetailVO;
import com.example.oa.business.kb.vo.KbDocVO;
import com.example.oa.business.kb.vo.KbImportResultVO;
import com.example.oa.business.kb.vo.KbRebuildVO;
import com.example.oa.business.kb.vo.KbSearchResultVO;
import com.example.oa.business.kb.vo.KbUploadResultVO;
import com.example.oa.common.annotation.OperationLog;
import com.example.oa.common.annotation.RequirePermission;
import com.example.oa.common.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 知识库：检索、语料导入、问答、单块原文（HTTP 层只管入参与 Result 包装）。
 * <p>
 * 接口的权限各不相同：
 * <ul>
 *   <li>{@code /search}、{@code /ask}、{@code /chunk/{id}}：{@code kb:ask}（全员）——
 *       问答与看原文都不写业务数据，属于只读能力；</li>
 *   <li>{@code /import}、{@code /docs}（增删查）、{@code /index/rebuild}：{@code kb:manage}（仅管理员）
 *       ——语料导入与知识库管理都是运维动作（B88 的列表/上传/删除/重建同此口径）。</li>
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
    private final KbManageService manageService;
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

    // ------------------------------------------------------------------ B88 知识库管理

    /**
     * 语料列表（管理页）：只列未删的，关键字匹配标题或 doc_key，可按分类筛。
     * 返回 {@code IPage}（`records[] + total + current + size`），与其它列表接口口径一致。
     */
    @GetMapping("/docs")
    @RequirePermission("kb:manage")
    public Result<IPage<KbDocVO>> listDocs(@RequestParam(required = false) String keyword,
                                           @RequestParam(required = false) String category,
                                           @RequestParam(required = false) Integer page,
                                           @RequestParam(required = false) Integer pageSize) {
        return Result.success(manageService.list(keyword, category, page, pageSize));
    }

    /**
     * 上传一篇 Markdown 并立即导入（同步，含向量化）：只收 .md、≤ 5 MB。
     * 落盘 → 解析 → 落库 → 重建索引，「问答能不能命中」由后面的 rebuild 保证。
     */
    @PostMapping("/docs")
    @RequirePermission("kb:manage")
    @OperationLog(module = "kb", action = "upload", detail = "知识库上传语料")
    public Result<KbUploadResultVO> uploadDoc(@RequestParam("file") MultipartFile file,
                                              @RequestParam(required = false) String docKey) {
        return Result.success(manageService.upload(file, docKey));
    }

    /**
     * 删除一篇：软删文档与全部块 + 删磁盘 .md + 重建索引。
     * 已删过的再删幂等成功；id 不存在报「文档不存在」。
     */
    @DeleteMapping("/docs/{id}")
    @RequirePermission("kb:manage")
    @OperationLog(module = "kb", action = "delete", detail = "知识库删除语料")
    public Result<Void> deleteDoc(@PathVariable("id") Long id) {
        manageService.delete(id);
        return Result.success();
    }

    /** 手动重建索引：整库还原 / SQL 直灌后索引不刷新的运维后门。 */
    @PostMapping("/index/rebuild")
    @RequirePermission("kb:manage")
    public Result<KbRebuildVO> rebuildIndex() {
        return Result.success(manageService.rebuild());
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
