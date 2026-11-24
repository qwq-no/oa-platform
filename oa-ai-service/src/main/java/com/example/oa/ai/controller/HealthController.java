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

    @GetMapping
    public Result<Map<String, Object>> health() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("service", serviceName);
        body.put("status", "UP");
        body.put("time", OffsetDateTime.now().toString());
        body.put("model", "deepseek-chat (not wired yet)");
        return Result.success(body);
    }
}
