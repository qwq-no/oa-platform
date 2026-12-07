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
 * <p>
 * B36 的稳定性改动：
 * <ul>
 *   <li>{@link HttpClient} 复用一个实例，不再每次调用新建连接池；</li>
 *   <li>429 / 5xx / 网络异常退避 {@value #RETRY_BACKOFF_MS}ms <b>只重试一次</b>（{@code ai.max-retries}）；</li>
 *   <li>日志里带上 {@code finish_reason}——输出被截断（{@code length}）与模型没吐 JSON 是两种完全不同的故障。</li>
 * </ul>
 */
@Slf4j
@Service
public class DeepSeekClient {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** 连接池复用：每次 new 一个 HttpClient 会白建一套线程与连接 */
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private static final long RETRY_BACKOFF_MS = 300;

    @Value("${ai.base-url:https://api.deepseek.com}")
    private String baseUrl;

    @Value("${ai.api-key:}")
    private String apiKey;

    @Value("${ai.model:deepseek-flash}")
    private String model;

    @Value("${ai.timeout-seconds:60}")
    private int timeoutSeconds;

    /** 429/5xx/网络异常的额外尝试次数；默认 1（合计最多 2 次调用） */
    @Value("${ai.max-retries:1}")
    private int maxRetries = 1;

    /** `/match` 等旧调用方的默认预算；三个端点自 B36 起都自己算预算，这里只为兼容保留 */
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
        String body;
        try {
            body = MAPPER.writeValueAsString(payload(systemPrompt, userPrompt, maxTokens));
        } catch (Exception e) {
            throw new BusinessException("请求序列化失败: " + e.getMessage());
        }

        int attempts = Math.max(0, maxRetries) + 1;
        Exception last = null;
        for (int attempt = 1; attempt <= attempts; attempt++) {
            if (attempt > 1) {
                sleepQuietly(RETRY_BACKOFF_MS);
            }
            try {
                HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl + "/chat/completions"))
                        .timeout(Duration.ofSeconds(timeoutSeconds))
                        .header("Content-Type", "application/json")
                        .header("Authorization", "Bearer " + apiKey)
                        .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                        .build();
                HttpResponse<String> response =
                        HTTP.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                int status = response.statusCode();
                if (status == 200) {
                    return parse(response.body());
                }
                // 常见：401 Key 无效、402 余额不足、429 限流、400 模型名不存在。
                // 必须把响应体打出来——B23 返工前这里只 warn 200 字，模型名无效时看起来像"没有建议"。
                log.error("DeepSeek 返回 {}（model={}, 第 {} 次）: {}", status, model, attempt,
                        truncate(response.body(), 800));
                if (retryable(status) && attempt < attempts) {
                    log.warn("DeepSeek {} 可重试，退避 {}ms 后再试一次", status, RETRY_BACKOFF_MS);
                    continue;
                }
                throw new BusinessException("模型调用失败（HTTP " + status + "）");
            } catch (BusinessException e) {
                throw e;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new BusinessException("模型调用被中断");
            } catch (Exception e) {
                last = e;
                if (attempt < attempts) {
                    log.warn("调用 DeepSeek 异常（第 {} 次），退避 {}ms 后再试一次: {}",
                            attempt, RETRY_BACKOFF_MS, e.getMessage());
                    continue;
                }
            }
        }
        log.error("调用 DeepSeek 异常", last);
        throw new BusinessException("模型调用异常: " + (last == null ? "未知" : last.getMessage()));
    }

    private Map<String, Object> payload(String systemPrompt, String userPrompt, int maxTokens) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", model);
        payload.put("temperature", 0);
        payload.put("max_tokens", maxTokens);
        payload.put("response_format", Map.of("type", "json_object"));
        payload.put("messages", List.of(
                Map.of("role", "system", "content", systemPrompt),
                Map.of("role", "user", "content", userPrompt)));
        return payload;
    }

    private ChatResult parse(String body) throws Exception {
        JsonNode root = MAPPER.readTree(body);
        JsonNode choice = root.path("choices").path(0);
        String content = choice.path("message").path("content").asText("");
        String finishReason = choice.path("finish_reason").asText("");
        int promptTokens = root.path("usage").path("prompt_tokens").asInt(0);
        int completionTokens = root.path("usage").path("completion_tokens").asInt(0);
        // finish_reason=length 表示预算被吃光（推理型模型常见：token 全花在 reasoning，content 为空）
        log.info("模型返回：finish_reason={}，内容 {} 字，token {}/{}",
                finishReason.isBlank() ? "?" : finishReason, content.length(),
                promptTokens, completionTokens);
        return new ChatResult(content, promptTokens, completionTokens);
    }

    /** 429 限流与 5xx 服务端错误可重试；4xx 的其余情况重试没有意义（Key/余额/模型名问题） */
    private static boolean retryable(int status) {
        return status == 429 || status >= 500;
    }

    private static void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static String truncate(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() <= max ? s : s.substring(0, max);
    }
}
