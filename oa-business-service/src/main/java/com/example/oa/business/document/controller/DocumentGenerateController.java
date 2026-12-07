package com.example.oa.business.document.controller;

import com.example.oa.business.document.dto.GenerateRequest;
import com.example.oa.business.document.exception.GenerateException;
import com.example.oa.business.document.service.GenerateService;
import com.example.oa.business.document.vo.GenerateResultVO;
import com.example.oa.common.annotation.OperationLog;
import com.example.oa.common.annotation.RequirePermission;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.result.Result;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 一键生成（B37）：渲染 → PDF → 盖章 → 签名 → 验签，前端一次调用拿到正式件。
 * <p>
 * 旧的四个端点（{@code render-values}、{@code /stamp}、{@code /sign}、{@code /verify}）保留不动，
 * 但前端从 B38 起不再逐个调。
 */
@Slf4j
@RestController
@RequestMapping("/document")
@RequiredArgsConstructor
public class DocumentGenerateController {

    private final GenerateService generateService;

    @RequirePermission("document:use")
    @OperationLog(module = "document", action = "generate", needIp = true, detail = "一键生成")
    @PostMapping("/generate")
    public Result<GenerateResultVO> generate(@RequestBody GenerateRequest request) {
        if (request == null || request.getTemplateId() == null) {
            throw new BusinessException("templateId 不能为空");
        }
        return Result.success(generateService.generate(request));
    }

    /**
     * 失败回 400，body 里带"停在哪一步"，前端据此显示"卡在盖章"这类提示。
     * <p>
     * 只在本控制器内生效，不影响其它接口的 200/code=0 约定。
     */
    @ExceptionHandler(GenerateException.class)
    public ResponseEntity<Result<GenerateResultVO>> handleGenerate(GenerateException e) {
        log.warn("一键生成失败: {}", e.getMsg());
        GenerateResultVO body = new GenerateResultVO();
        body.setSteps(e.getSteps());
        return ResponseEntity.badRequest().body(Result.build(0, e.getMsg(), body));
    }
}
