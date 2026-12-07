package com.example.oa.business.document.controller;

import com.example.oa.business.document.dto.ParseTextRequest;
import com.example.oa.business.document.service.TextParseService;
import com.example.oa.business.document.vo.ParseTextResultVO;
import com.example.oa.common.annotation.RequirePermission;
import com.example.oa.common.result.Result;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 无源录入的文本识别入口（B34）。
 * <p>
 * 只读：不写任务、不写 {@code doc_extract_*}、不写字典。前端把结果填进表，用户确认后再走
 * 已有的 {@code render-values} 生成。
 */
@Slf4j
@RestController
@RequestMapping("/document")
@RequiredArgsConstructor
public class DocumentTextController {

    private final TextParseService textParseService;

    @RequirePermission("document:extract")
    @PostMapping("/parse-text")
    public Result<ParseTextResultVO> parseText(@RequestBody ParseTextRequest request) {
        if (request == null) {
            return Result.error("请求体不能为空");
        }
        return Result.success(textParseService.parse(request.getTemplateId(), request.getText()));
    }
}
