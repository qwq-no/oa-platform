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

    @Value("${ai.model:deepseek-flash}")
    private String model;

    @Value("${ai.timeout-seconds:60}")
    private int timeoutSeconds;

    /** `/match` 等旧调用方的默认预算（B23 返工只给 suggest-keys 单独放宽，不动老接口） */
    public static final int DEFAULT_MAX_TOKENS = 900;

    public record ChatResult(String content, int promptTokens, int completionTokens) {
    }

    public boolean configured() {
        return apiKey != null && !apiKey.isBlank();
    }

    public ChatResult chat(String systemPrompt, String userPrompt) {
        return chat(systemPrompt, userPrompt, DEFAULT_MAX_TOKENS);
    }

    /**
     * @param maxTokens 本次输出预算。批量命名这类"输出条数与输入条数同阶"的任务要放大，
     *                  否则 JSON 会被截断（B23 返工实测：900 时 10 个标签整批丢弃）
     */
    public ChatResult chat(String systemPrompt, String userPrompt, int maxTokens) {
        if (!configured()) {
            throw new BusinessException("未配置 DeepSeek API Key（设置环境变量 DEEPSEEK_API_KEY）");
        }
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("model", model);
            payload.put("temperature", 0);
            payload.put("max_tokens", maxTokens);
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
                // 常见：401 Key 无效、402 余额不足、429 限流、400 模型名不存在。
                // 必须把响应体打出来——B23 返工前这里只 warn 200 字，模型名无效时看起来像"没有建议"。
                log.error("DeepSeek 返回 {}（model={}）: {}", response.statusCode(), model,
                        truncate(response.body(), 800));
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
