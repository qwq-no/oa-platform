package com.example.oa.ai.controller;

import com.example.oa.common.result.Result;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 健康检查。M0 用于验证 Nacos 注册与网关转发是否打通。
 */
@RestController
@RequestMapping("/health")
public class HealthController {

    @Value("${spring.application.name:oa-ai-service}")
    private String serviceName;

    @Value("${ai.api-key:}")
    private String apiKey;

    @Value("${ai.model:deepseek-flash}")
    private String model;

    @GetMapping
    public Result<Map<String, Object>> health() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("service", serviceName);
        body.put("status", "UP");
        body.put("time", OffsetDateTime.now().toString());
        body.put("model", model);
        // 只报告"是否配置"，绝不回显 Key 本身
        boolean configured = apiKey != null && !apiKey.isBlank() && !apiKey.contains("替换");
        body.put("apiKeyConfigured", configured);
        return Result.success(body);
    }
}
