package com.example.oa.business.document.controller;

import com.example.oa.common.result.Result;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 文档模块健康检查。M0 用于验证网关 → business → 文档模块 的链路。
 */
@RestController
@RequestMapping("/document")
public class DocumentHealthController {

    @Value("${document.storage.root:./data/document}")
    private String storageRoot;

    @GetMapping("/health")
    public Result<Map<String, Object>> health() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("module", "document");
        body.put("status", "UP");
        body.put("storageRoot", storageRoot);
        body.put("time", OffsetDateTime.now().toString());
        return Result.success(body);
    }
}
