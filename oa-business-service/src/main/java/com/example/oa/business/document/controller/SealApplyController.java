package com.example.oa.business.document.controller;

import com.example.oa.business.context.UserContext;
import com.example.oa.business.document.entity.DocSealApply;
import com.example.oa.business.document.service.SealApplyService;
import com.example.oa.common.annotation.OperationLog;
import com.example.oa.common.annotation.RequirePermission;
import com.example.oa.common.result.Result;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 用印申请与审批。销售等岗位没有免审权限，必须先走这里拿到 APPROVED 才能盖章。
 */
@Slf4j
@RestController
@RequestMapping("/document/seal-applies")
@RequiredArgsConstructor
public class SealApplyController {

    private final SealApplyService sealApplyService;

    /** 发起申请（直接进入待审批） */
    @RequirePermission("seal:apply")
    @OperationLog(module = "document", action = "apply", needIp = true, detail = "用印申请 fileId=#p0")
    @PostMapping
    public Result<DocSealApply> create(@RequestParam Long fileId,
                                       @RequestParam Long sealId,
                                       @RequestParam String reason,
                                       @RequestParam(defaultValue = "1") int copies) {
        return Result.success(sealApplyService.create(fileId, sealId, reason, copies,
                UserContext.getUserId(), null));
    }

    @RequirePermission("seal:approve")
    @OperationLog(module = "document", action = "approve", needIp = true, detail = "审批用印 #{p0}")
    @PostMapping("/{id}/approve")
    public Result<DocSealApply> approve(@PathVariable Long id) {
        return Result.success(sealApplyService.approve(id, UserContext.getUserId()));
    }

    @RequirePermission("seal:approve")
    @OperationLog(module = "document", action = "reject", needIp = true, detail = "驳回用印 #{p0}")
    @PostMapping("/{id}/reject")
    public Result<DocSealApply> reject(@PathVariable Long id, @RequestParam String reason) {
        return Result.success(sealApplyService.reject(id, UserContext.getUserId(), reason));
    }

    @RequirePermission("document:use")
    @GetMapping("/my")
    public Result<List<DocSealApply>> my() {
        return Result.success(sealApplyService.listMine(UserContext.getUserId()));
    }

    @RequirePermission("seal:approve")
    @GetMapping("/pending")
    public Result<List<DocSealApply>> pending() {
        return Result.success(sealApplyService.listPending());
    }

    @RequirePermission("document:use")
    @GetMapping("/{id}")
    public Result<DocSealApply> detail(@PathVariable Long id) {
        DocSealApply apply = sealApplyService.require(id);
        sealApplyService.ensureOwner(apply, UserContext.getUserId());
        return Result.success(apply);
    }

    /** 审批通过率等简单统计，后端演示用 */
    @RequirePermission("seal:approve")
    @GetMapping("/stats")
    public Result<Map<String, Object>> stats() {
        return Result.success(Map.of(
                "pending", sealApplyService.listPending().size()
        ));
    }
}
