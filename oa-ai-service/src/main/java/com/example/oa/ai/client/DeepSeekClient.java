package com.example.oa.ai.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.example.oa.common.exception.BusinessException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * DeepSeek 对话接口的最小封装。
 * <p>
 * 只做一件事：发一次 chat/completions，拿回文本与 token 用量。
 * 调用成本由调用方控制（见 MatchController：整篇文档只发一次请求）。
 */
@Slf4j
@Service
public class DeepSeekClient {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Value("${ai.base-url:https://api.deepseek.com}")
    private String baseUrl;

    @Value("${ai.api-key:}")
    private String apiKey;

    @Value("${ai.model:deepseek-chat}")
    private String model;

    @Value("${ai.timeout-seconds:60}")
    private int timeoutSeconds;

    public record ChatResult(String content, int promptTokens, int completionTokens) {
    }

    public boolean configured() {
        return apiKey != null && !apiKey.isBlank();
    }

    public ChatResult chat(String systemPrompt, String userPrompt) {
        if (!configured()) {
            throw new BusinessException("未配置 DeepSeek API Key（设置环境变量 DEEPSEEK_API_KEY）");
        }
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("model", model);
            payload.put("temperature", 0);
            payload.put("max_tokens", 900);
            payload.put("response_format", Map.of("type", "json_object"));
            payload.put("messages", List.of(
                    Map.of("role", "system", "content", systemPrompt),
                    Map.of("role", "user", "content", userPrompt)));

            HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + "/chat/completions"))
                    .timeout(Duration.ofSeconds(timeoutSeconds))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(MAPPER.writeValueAsString(payload), StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                // 常见：401 Key 无效、402 余额不足、429 限流
                log.warn("DeepSeek 返回 {}: {}", response.statusCode(), truncate(response.body(), 200));
                throw new BusinessException("模型调用失败（HTTP " + response.statusCode() + "）");
            }

            JsonNode root = MAPPER.readTree(response.body());
            String content = root.path("choices").path(0).path("message").path("content").asText("");
            int promptTokens = root.path("usage").path("prompt_tokens").asInt(0);
            int completionTokens = root.path("usage").path("completion_tokens").asInt(0);
            return new ChatResult(content, promptTokens, completionTokens);
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("调用 DeepSeek 异常", e);
            throw new BusinessException("模型调用异常: " + e.getMessage());
        }
    }

    private static String truncate(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() <= max ? s : s.substring(0, max);
    }
}
