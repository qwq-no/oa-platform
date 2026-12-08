package com.example.oa.business.kb.controller;

import com.example.oa.business.kb.dto.KbAskRequest;
import com.example.oa.business.kb.dto.KbSearchRequest;
import com.example.oa.business.kb.service.KbAskService;
import com.example.oa.business.kb.service.KbImportService;
import com.example.oa.business.kb.service.KbIndexService;
import com.example.oa.business.kb.vo.KbImportResultVO;
import com.example.oa.business.kb.vo.KbSearchResultVO;
import com.example.oa.common.annotation.OperationLog;
import com.example.oa.common.annotation.RequirePermission;
import com.example.oa.common.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 知识库：检索、语料导入、问答（HTTP 层只管入参与 Result 包装）。
 * <p>
 * 三个接口的权限各不相同：
 * <ul>
 *   <li>{@code /search} /ask}：{@code kb:ask}（全员）——问答不写业务数据，属于只读能力；</li>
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

    /** 词法检索。空查询返回空数组（200），不报错。 */
    @PostMapping("/search")
    @RequirePermission("kb:ask")
    public Result<KbSearchResultVO> search(@RequestBody(required = false) KbSearchRequest request) {
        KbSearchRequest req = request == null ? new KbSearchRequest() : request;
        return Result.success(indexService.search(req.getQuery(), req.getTopK()));
    }

    /** 扫描 data/kb 重导入。单篇失败不影响其它篇，失败逐条返回。 */
    @PostMapping("/import")
    @RequirePermission("kb:manage")
    public Result<KbImportResultVO> importAll() {
        return Result.success(importService.importAll());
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
