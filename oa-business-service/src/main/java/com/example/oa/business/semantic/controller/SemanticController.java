package com.example.oa.business.semantic.controller;

import com.example.oa.business.semantic.dto.ApprovalChainRequest;
import com.example.oa.business.semantic.dto.SemanticQueryRequest;
import com.example.oa.business.semantic.service.ApprovalChainService;
import com.example.oa.business.semantic.service.SemanticQueryService;
import com.example.oa.business.semantic.support.SemanticRequestException;
import com.example.oa.business.semantic.vo.ApprovalChainVO;
import com.example.oa.business.semantic.vo.SemanticCatalogVO;
import com.example.oa.business.semantic.vo.SemanticConflictVO;
import com.example.oa.business.semantic.vo.SemanticQueryResultVO;
import com.example.oa.common.annotation.RequirePermission;
import com.example.oa.common.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 语义层的只读接口（{@code 56} 才接问答链路，本批只让人和模型都能直接查）。
 * <p>
 * 错误口径：未知实体 / 非白名单字段 / 跳数超限 → <b>400</b> 并说明可用值；
 * 其余（数据库不可用等）仍走全局 500。这类"调用方传错"不该混进 500。
 */
@RestController
@RequestMapping("/semantic")
@RequiredArgsConstructor
public class SemanticController {

    private final SemanticQueryService queryService;
    private final ApprovalChainService chainService;

    @GetMapping("/catalog")
    @RequirePermission("semantic:read")
    public Result<SemanticCatalogVO> catalog() {
        return Result.success(queryService.catalog());
    }

    @PostMapping("/query")
    @RequirePermission("semantic:read")
    public ResponseEntity<Result<SemanticQueryResultVO>> query(
            @RequestBody(required = false) SemanticQueryRequest request) {
        try {
            return ResponseEntity.ok(Result.success(queryService.query(request)));
        } catch (SemanticRequestException e) {
            return ResponseEntity.badRequest().body(Result.error(e.getMessage()));
        }
    }

    /**
     * 审批链：规则算"要谁"，resolver 算"是谁"（B59）。{@code days<=0} 是业务拒绝（code=0），
     * 缺参/员工不存在是调用方错误（400），空池是 `incomplete`（200 + code=1）。
     */
    @PostMapping("/approval-chain")
    @RequirePermission("semantic:read")
    public ResponseEntity<Result<ApprovalChainVO>> approvalChain(
            @RequestBody(required = false) ApprovalChainRequest request) {
        try {
            return ResponseEntity.ok(Result.success(chainService.resolve(request)));
        } catch (SemanticRequestException e) {
            return ResponseEntity.badRequest().body(Result.error(e.getMessage()));
        }
    }

    @GetMapping("/rules/conflicts")
    @RequirePermission("semantic:read")
    public Result<SemanticConflictVO> conflicts() {
        return Result.success(queryService.conflicts());
    }
}
