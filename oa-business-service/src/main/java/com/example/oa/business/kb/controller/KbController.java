package com.example.oa.business.kb.controller;

import com.example.oa.business.kb.dto.KbSearchRequest;
import com.example.oa.business.kb.service.KbImportService;
import com.example.oa.business.kb.service.KbIndexService;
import com.example.oa.business.kb.vo.KbImportResultVO;
import com.example.oa.business.kb.vo.KbSearchResultVO;
import com.example.oa.common.annotation.RequirePermission;
import com.example.oa.common.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 知识库：检索与语料导入（HTTP 层只管入参与 Result 包装）。
 * <p>
 * 本批只有这两个接口：检索不生成、不落库；导入是运维动作，仅管理员。
 * 前端入口与问答接口是 48/51 的事。
 */
@RestController
@RequestMapping("/kb")
@RequiredArgsConstructor
public class KbController {

    private final KbIndexService indexService;
    private final KbImportService importService;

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
}
