package com.example.oa.ai.client;

import com.example.oa.ai.support.AiCallException;
import com.example.oa.common.exception.BusinessException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.util.function.Consumer;
import java.util.stream.Stream;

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
 * B48 新增两条能力：
 * <ul>
 *   <li>{@link #complete} 返回 {@code finish_reason} 与 reasoning token，供知识问答区分"截断"与"没材料"；</li>
 *   <li>{@link #stream} 按行读上游 SSE，把 {@code delta.reasoning_content} 与 {@code delta.content}
 *       分别回调；异常统一成带 {@link AiCallException.Kind} 的可识别错误
 *       （上游 5xx / 首包解析失败 / 截断），不抛裸 RuntimeException。</li>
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

    /** token 用量；{@code reasoningTokens} 是推理型模型单列的思考 token（B48 起进成本核算） */
    public record Usage(int promptTokens, int completionTokens, int reasoningTokens) {

        public static final Usage ZERO = new Usage(0, 0, 0);

        public Usage plus(Usage other) {
            if (other == null) {
                return this;
            }
            return new Usage(promptTokens + other.promptTokens,
                    completionTokens + other.completionTokens,
                    reasoningTokens + other.reasoningTokens);
        }
    }

    /**
     * 一次性结果：{@code content} 是正文，{@code finishReason} 用来区分
     * "模型答完了"（stop）与"预算被吃光"（length）。
     */
    public record Completion(String content, String reasoningContent, String finishReason, Usage usage) {
    }

    /** 流式增量：两个字段都可能为空（思考块只有 reasoning，答案块只有 content） */
    public record StreamDelta(String reasoning, String content) {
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
        Completion completion = complete(systemPrompt, userPrompt, maxTokens);
        return new ChatResult(completion.content(),
                completion.usage().promptTokens(), completion.usage().completionTokens());
    }

    /** JSON 模式的一次性补全；失败抛 {@link BusinessException}（含上游状态码文案）。 */
    public Completion complete(String systemPrompt, String userPrompt, int maxTokens) {
        return complete(systemPrompt, userPrompt, maxTokens, true);
    }

    /**
     * @param thinking 是否让模型开思考。{@code deepseek-flash} 默认开，
     *                 且<b>思考 token 与正文共用 max_tokens</b>——判定这种"只要一个短 JSON"的任务
     *                 必须关掉，否则预算全被 reasoning 吃掉、finish_reason=length、正文为空
     *                 （B48 实测：判定预算 300/900 时思考 469/1441 字，正文 0 字）。
     */
    public Completion complete(String systemPrompt, String userPrompt, int maxTokens, boolean thinking) {
        if (!configured()) {
            throw new AiCallException(AiCallException.Kind.NOT_CONFIGURED,
                    "未配置 DeepSeek API Key（设置环境变量 DEEPSEEK_API_KEY）");
        }
        String body = serialize(payload(systemPrompt, userPrompt, maxTokens, true, false, thinking));
        HttpResponse<String> response = send(body);
        return parseCompletion(response.body());
    }

    /**
     * 纯文本补全（<b>不开 JSON 模式</b>）：改写、摘要这类"只要一句话"的任务用它。
     * <p>
     * B52 实测的坑：用 JSON 模式跑"只输出改写后的问题、不要输出 JSON"这套提示词，
     * {@code deepseek-flash} 会回 <b>一整串空格</b>（finish_reason=stop、content 14 个空格），
     * 既不报错也没内容。约束冲突时模型选了"合法的空"；关掉 JSON 模式就正常了。
     */
    public Completion completeText(String systemPrompt, String userPrompt, int maxTokens) {
        return completeText(systemPrompt, userPrompt, maxTokens, false);
    }

    public Completion completeText(String systemPrompt, String userPrompt, int maxTokens, boolean thinking) {
        if (!configured()) {
            throw new AiCallException(AiCallException.Kind.NOT_CONFIGURED,
                    "未配置 DeepSeek API Key（设置环境变量 DEEPSEEK_API_KEY）");
        }
        String body = serialize(payload(systemPrompt, userPrompt, maxTokens, false, false, thinking));
        HttpResponse<String> response = send(body);
        return parseCompletion(response.body());
    }

    /**
     * 流式补全：按行读上游 {@code data: {...}}，把 reasoning / content 增量交给调用方。
     * <p>
     * 不重试——流已经开出去，重试会在客户端造成"答案重复"，重试策略放调用方（business 的非流式兜底）。
     *
     * @return 累计后的完整结果（正文 + 用量 + finish_reason）
     */
    public Completion stream(String systemPrompt, String userPrompt, int maxTokens,
                             boolean thinking, Consumer<StreamDelta> onDelta) {
        if (!configured()) {
            throw new AiCallException(AiCallException.Kind.NOT_CONFIGURED,
                    "未配置 DeepSeek API Key（设置环境变量 DEEPSEEK_API_KEY）");
        }
        String body = serialize(payload(systemPrompt, userPrompt, maxTokens, false, true, thinking));
        HttpRequest request = baseRequest()
                .header("Accept", "text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();

        HttpResponse<Stream<String>> response;
        try {
            response = HTTP.send(request, HttpResponse.BodyHandlers.ofLines());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AiCallException(AiCallException.Kind.UPSTREAM_5XX, "模型流式调用被中断");
        } catch (Exception e) {
            throw new AiCallException(AiCallException.Kind.UPSTREAM_5XX,
                    "模型流式调用异常: " + e.getMessage());
        }
        // 已经把响应头收下来了：非 200 只能读到这里，按上游错误处理
        if (response.statusCode() != 200) {
            String err = response.body().limit(20).reduce("", (a, b) -> a + b);
            log.error("DeepSeek 流式返回 {}（model={}）: {}", response.statusCode(), model, truncate(err, 800));
            throw new AiCallException(AiCallException.Kind.UPSTREAM_5XX,
                    "模型调用失败（HTTP " + response.statusCode() + "）");
        }

        StringBuilder content = new StringBuilder();
        StringBuilder reasoning = new StringBuilder();
        Usage usage = Usage.ZERO;
        String finishReason = "";
        try (Stream<String> lines = response.body()) {
            for (String line : (Iterable<String>) lines::iterator) {
                KbStreamParser.Parsed parsed;
                try {
                    parsed = KbStreamParser.parse(line);
                } catch (Exception e) {
                    throw new AiCallException(AiCallException.Kind.PARSE_ERROR,
                            "上游 SSE 行无法解析: " + e.getMessage());
                }
                if (parsed == null) {
                    continue;
                }
                if (parsed.done()) {
                    break;
                }
                if (parsed.usage() != null) {
                    usage = parsed.usage();
                }
                if (!parsed.finishReason().isBlank()) {
                    finishReason = parsed.finishReason();
                }
                if (!parsed.reasoning().isEmpty() || !parsed.content().isEmpty()) {
                    reasoning.append(parsed.reasoning());
                    content.append(parsed.content());
                    onDelta.accept(new StreamDelta(parsed.reasoning(), parsed.content()));
                }
            }
        }
        log.info("模型流式返回：finish_reason={}，正文 {} 字，思考 {} 字，token {}/{}/{}",
                finishReason.isBlank() ? "?" : finishReason, content.length(), reasoning.length(),
                usage.promptTokens(), usage.completionTokens(), usage.reasoningTokens());
        return new Completion(content.toString(), reasoning.toString(), finishReason, usage);
    }

    private HttpRequest.Builder baseRequest() {
        return HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/chat/completions"))
                .timeout(Duration.ofSeconds(timeoutSeconds))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + apiKey);
    }

    private String serialize(Map<String, Object> payload) {
        try {
            return MAPPER.writeValueAsString(payload);
        } catch (Exception e) {
            throw new BusinessException("请求序列化失败: " + e.getMessage());
        }
    }

    /** 带一次退避重试的同步调用：只有 429/5xx 才值得重试，4xx 的其余情况重试没有意义。 */
    private HttpResponse<String> send(String body) {
        int attempts = Math.max(0, maxRetries) + 1;
        Exception last = null;
        for (int attempt = 1; attempt <= attempts; attempt++) {
            if (attempt > 1) {
                sleepQuietly(RETRY_BACKOFF_MS);
            }
            try {
                HttpRequest request = baseRequest()
                        .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                        .build();
                HttpResponse<String> response =
                        HTTP.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                int status = response.statusCode();
                if (status == 200) {
                    return response;
                }
                // 常见：401 Key 无效、402 余额不足、429 限流、400 模型名不存在。
                // 必须把响应体打出来——B23 返工前这里只 warn 200 字，模型名无效时看起来像"没有建议"。
                log.error("DeepSeek 返回 {}（model={}, 第 {} 次）: {}", status, model, attempt,
                        truncate(response.body(), 800));
                if (retryable(status) && attempt < attempts) {
                    log.warn("DeepSeek {} 可重试，退避 {}ms 后再试一次", status, RETRY_BACKOFF_MS);
                    continue;
                }
                throw new AiCallException(AiCallException.Kind.UPSTREAM_5XX,
                        "模型调用失败（HTTP " + status + "）");
            } catch (AiCallException e) {
                throw e;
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
        throw new AiCallException(AiCallException.Kind.UPSTREAM_5XX,
                "模型调用异常: " + (last == null ? "未知" : last.getMessage()));
    }

    private Completion parseCompletion(String body) {
        JsonNode root;
        try {
            root = MAPPER.readTree(body);
        } catch (Exception e) {
            throw new AiCallException(AiCallException.Kind.PARSE_ERROR,
                    "模型响应不是 JSON: " + e.getMessage());
        }
        JsonNode choice = root.path("choices").path(0);
        String content = choice.path("message").path("content").asText("");
        String reasoning = choice.path("message").path("reasoning_content").asText("");
        String finishReason = choice.path("finish_reason").asText("");
        Usage usage = usageOf(root);
        // finish_reason=length 表示预算被吃光（推理型模型常见：token 全花在 reasoning，content 为空）
        log.info("模型返回：finish_reason={}，内容 {} 字，思考 {} 字，token {}/{}/{}",
                finishReason.isBlank() ? "?" : finishReason, content.length(), reasoning.length(),
                usage.promptTokens(), usage.completionTokens(), usage.reasoningTokens());
        return new Completion(content, reasoning, finishReason, usage);
    }

    static Usage usageOf(JsonNode root) {
        JsonNode usage = root.path("usage");
        if (usage.isMissingNode() || usage.isNull()) {
            return Usage.ZERO;
        }
        return new Usage(usage.path("prompt_tokens").asInt(0),
                usage.path("completion_tokens").asInt(0),
                usage.path("completion_tokens_details").path("reasoning_tokens").asInt(0));
    }

    private Map<String, Object> payload(String systemPrompt, String userPrompt, int maxTokens,
                                        boolean jsonMode, boolean stream, boolean thinking) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", model);
        payload.put("temperature", 0);
        payload.put("max_tokens", maxTokens);
        if (!thinking) {
            // DeepSeek 的开关；不开思考时推理 token 不会挤占 max_tokens
            payload.put("thinking", Map.of("type", "disabled"));
        }
        if (jsonMode) {
            payload.put("response_format", Map.of("type", "json_object"));
        }
        if (stream) {
            payload.put("stream", true);
            // 不打开这个开关，流式响应里一个 usage 都没有，成本就只能靠估算
            payload.put("stream_options", Map.of("include_usage", true));
        }
        payload.put("messages", List.of(
                Map.of("role", "system", "content", systemPrompt),
                Map.of("role", "user", "content", userPrompt)));
        return payload;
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
