package com.example.oa.business.kb.client;

import com.example.oa.business.kb.support.KbModelException;
import com.example.oa.business.kb.vo.KbUsageVO;
import com.example.oa.common.dto.KbAnswerRequest;
import com.example.oa.common.dto.KbAnswerResponse;
import com.example.oa.common.dto.KbIntentRequest;
import com.example.oa.common.dto.KbIntentResponse;
import com.example.oa.common.dto.KbJudgeRequest;
import com.example.oa.common.dto.KbJudgeResponse;
import com.example.oa.common.dto.KbRewriteRequest;
import com.example.oa.common.dto.KbRewriteResponse;
import com.example.oa.common.dto.KbSummarizeRequest;
import com.example.oa.common.dto.KbSummarizeResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

/**
 * 调 ai-service 的问答能力（B48）。
 * <p>
 * 为什么不用 Feign：非流式两个接口用什么都行，但流式那条要"边收边转发"——
 * Feign 的 decoder 会把整个响应体读完再交出来，等于把流式退化成非流式。
 * 所以这里统一用 {@link HttpClient} 直连（与文档模块调的 Gotenberg 是同一套做法），
 * 地址走 {@code kb.ai.base-url}，默认 {@code http://localhost:8083}。
 * <p>
 * 两个时限在这里强制：
 * <ul>
 *   <li><b>首 token</b>（默认 8s）：起一个读线程 + {@link CountDownLatch}，超时直接取消；</li>
 *   <li><b>整轮</b>（默认 20s）：从首 token 到达起算，剩余预算内没读完就掐断。</li>
 * </ul>
 * 取消用 {@code Future.cancel(true)}：读线程阻塞在 socket 上时，中断会让 {@code send} 退出。
 */
@Slf4j
@Service
public class KbModelClient {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final String baseUrl;
    private final long firstTokenMs;
    private final long totalMs;
    /** B52：改写/摘要这类小任务的时限，比整轮短——它们是增强，卡住就该立刻退回去 */
    private final long contextMs;
    private final HttpClient http;

    public KbModelClient(@Value("${kb.ai.base-url:http://localhost:8083}") String baseUrl,
                         @Value("${kb.ai.first-token-ms:8000}") long firstTokenMs,
                         @Value("${kb.ai.total-ms:20000}") long totalMs,
                         @Value("${kb.ai.context-ms:6000}") long contextMs) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.firstTokenMs = firstTokenMs;
        this.totalMs = totalMs;
        this.contextMs = contextMs;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(Math.min(3000, totalMs)))
                .build();
    }

    // ------------------------------------------------------------------ 判定

    public KbJudgeResponse judge(KbJudgeRequest request) {
        JsonNode data = unwrap(post("/kb/judge", request, totalMs));
        try {
            return MAPPER.treeToValue(data, KbJudgeResponse.class);
        } catch (Exception e) {
            throw new KbModelException(KbModelException.Kind.PARSE_ERROR, "判定结果结构不符: " + e.getMessage());
        }
    }

    // ---------------------------------------------------------------- 意图判定

    /**
     * 意图判定（B59）。时限用 {@code context-ms}（小任务，比整轮短）：
     * 判定是路由的"前置增强"，卡住就该立刻退回去走 policy。
     */
    public KbIntentResponse intent(KbIntentRequest request) {
        JsonNode data = unwrap(post("/kb/intent", request, contextMs));
        try {
            return MAPPER.treeToValue(data, KbIntentResponse.class);
        } catch (Exception e) {
            throw new KbModelException(KbModelException.Kind.PARSE_ERROR, "意图判定结果结构不符: " + e.getMessage());
        }
    }

    // ---------------------------------------------------------------- 非流式

    public KbAnswerResponse answer(KbAnswerRequest request) {
        request.setStream(false);
        JsonNode data = unwrap(post("/kb/answer", request, totalMs));
        try {
            return MAPPER.treeToValue(data, KbAnswerResponse.class);
        } catch (Exception e) {
            throw new KbModelException(KbModelException.Kind.PARSE_ERROR, "生成结果结构不符: " + e.getMessage());
        }
    }

    // ---------------------------------------------------------------- 多轮上下文

    /**
     * 查询改写（B52）。失败一律抛 {@link KbModelException}，由调用方退回原问题——
     * 多轮是增强，不能让改写挂了整轮问答也挂。
     */
    public KbRewriteResponse rewrite(KbRewriteRequest request) {
        JsonNode data = unwrap(post("/kb/rewrite", request, contextMs));
        try {
            return MAPPER.treeToValue(data, KbRewriteResponse.class);
        } catch (Exception e) {
            throw new KbModelException(KbModelException.Kind.PARSE_ERROR, "改写结果结构不符: " + e.getMessage());
        }
    }

    /** 摘要压缩（B52）。失败语义同上：保留旧摘要继续往下走。 */
    public KbSummarizeResponse summarize(KbSummarizeRequest request) {
        JsonNode data = unwrap(post("/kb/summarize", request, contextMs));
        try {
            return MAPPER.treeToValue(data, KbSummarizeResponse.class);
        } catch (Exception e) {
            throw new KbModelException(KbModelException.Kind.PARSE_ERROR, "摘要结果结构不符: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ 流式

    public interface DeltaListener {
        void onDelta(Delta delta);
    }

    public record Delta(String reasoning, String content) {
    }

    /**
     * 流式结果。{@code failure != null} 表示没拿到完整答案，调用方按
     * {@link com.example.oa.business.kb.support.KbDegradation} 决定重试还是拒答。
     */
    public record StreamOutcome(String text, List<Long> citations, KbUsageVO usage,
                                String finishReason, KbModelException.Kind failure, String failureDetail) {

        public boolean ok() {
            return failure == null;
        }

        public static StreamOutcome failed(KbModelException.Kind kind, String detail) {
            return new StreamOutcome("", List.of(), new KbUsageVO(), "", kind, detail);
        }
    }

    public StreamOutcome answerStream(KbAnswerRequest request, DeltaListener listener) {
        request.setStream(true);
        String payload;
        try {
            payload = MAPPER.writeValueAsString(request);
        } catch (Exception e) {
            return StreamOutcome.failed(KbModelException.Kind.PARSE_ERROR, "请求序列化失败");
        }

        long startMs = System.currentTimeMillis();
        CountDownLatch firstSignal = new CountDownLatch(1);
        AtomicLong firstAtMs = new AtomicLong(0L);
        AtomicReference<StreamOutcome> success = new AtomicReference<>();
        AtomicReference<KbModelException> failure = new AtomicReference<>();

        ExecutorService reader = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "kb-answer-reader");
            thread.setDaemon(true);
            return thread;
        });
        Future<?> future = reader.submit(() -> {
            try {
                success.set(readStream(payload, listener, firstSignal, firstAtMs));
            } catch (KbModelException e) {
                failure.set(e);
                firstSignal.countDown();
            } catch (Exception e) {
                failure.set(new KbModelException(KbModelException.Kind.UPSTREAM_5XX,
                        "读取流式响应异常: " + e.getMessage()));
                firstSignal.countDown();
            }
        });

        try {
            if (!firstSignal.await(firstTokenMs, TimeUnit.MILLISECONDS)) {
                future.cancel(true);
                log.warn("首 token 超过 {}ms，取消本轮生成", firstTokenMs);
                return StreamOutcome.failed(KbModelException.Kind.FIRST_TOKEN_TIMEOUT,
                        "首 token 超过 " + firstTokenMs + "ms");
            }
            // 首 token 实际到达时刻起算剩余预算，而不是固定 total - firstToken
            long used = Math.max(0L, firstAtMs.get() - startMs);
            long remaining = Math.max(500L, totalMs - used);
            future.get(remaining, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            log.warn("整轮超过 {}ms，掐断生成", totalMs);
            return StreamOutcome.failed(KbModelException.Kind.TOTAL_TIMEOUT, "整轮超过 " + totalMs + "ms");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            future.cancel(true);
            return StreamOutcome.failed(KbModelException.Kind.UPSTREAM_5XX, "等待流式响应被中断");
        } catch (ExecutionException e) {
            future.cancel(true);
        } finally {
            reader.shutdownNow();
        }

        if (failure.get() != null) {
            KbModelException e = failure.get();
            return StreamOutcome.failed(e.getKind(), e.getMessage());
        }
        StreamOutcome outcome = success.get();
        if (outcome == null) {
            return StreamOutcome.failed(KbModelException.Kind.UPSTREAM_5XX, "流式响应没有结果");
        }
        return outcome;
    }

    private StreamOutcome readStream(String payload, DeltaListener listener,
                                     CountDownLatch firstSignal, AtomicLong firstAtMs) {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/kb/answer"))
                .timeout(Duration.ofMillis(totalMs))
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                .build();
        HttpResponse<Stream<String>> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofLines());
        } catch (HttpTimeoutException e) {
            throw new KbModelException(KbModelException.Kind.TOTAL_TIMEOUT, "建立流式连接超时");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new KbModelException(KbModelException.Kind.UPSTREAM_5XX, "流式调用被中断");
        } catch (Exception e) {
            throw new KbModelException(KbModelException.Kind.UPSTREAM_5XX, "流式调用失败: " + e.getMessage());
        }
        if (response.statusCode() != 200) {
            StringBuilder err = new StringBuilder();
            try (Stream<String> body = response.body()) {
                body.limit(5).forEach(line -> err.append(line).append(' '));
            }
            throw new KbModelException(KbModelException.Kind.UPSTREAM_5XX,
                    "ai-service HTTP " + response.statusCode() + " " + err);
        }

        StringBuilder text = new StringBuilder();
        List<Long> citations = List.of();
        KbUsageVO usage = new KbUsageVO();
        String finishReason = "";
        try (Stream<String> lines = response.body()) {
            for (String line : (Iterable<String>) lines::iterator) {
                if (line == null) {
                    continue;
                }
                String trimmed = line.trim();
                if (!trimmed.startsWith("data:")) {
                    continue;
                }
                String data = trimmed.substring("data:".length()).trim();
                if (data.isEmpty()) {
                    continue;
                }
                JsonNode node;
                try {
                    node = MAPPER.readTree(data);
                } catch (Exception e) {
                    throw new KbModelException(KbModelException.Kind.PARSE_ERROR,
                            "SSE 帧不是 JSON: " + abbreviate(data));
                }
                // 收到任何一帧都算"首 token 已到"：哪怕是 error/done，也不该再按超时处理
                firstAtMs.compareAndSet(0L, System.currentTimeMillis());
                firstSignal.countDown();
                String type = node.path("type").asText("");
                switch (type) {
                    case "reasoning" -> listener.onDelta(new Delta(node.path("delta").asText(""), ""));
                    case "answer" -> {
                        String delta = node.path("delta").asText("");
                        text.append(delta);
                        listener.onDelta(new Delta("", delta));
                    }
                    case "done" -> {
                        citations = readLongs(node.path("citations"));
                        usage = readUsage(node);
                        finishReason = node.path("finishReason").asText("");
                    }
                    case "error" -> throw new KbModelException(
                            KbModelException.mine(node.path("kind").asText("") + ":"),
                            node.path("msg").asText(""));
                    default -> {
                        // 未知类型：忽略，不让协议扩展打断本轮
                    }
                }
            }
        }
        return new StreamOutcome(text.toString(), citations, usage, finishReason, null, null);
    }

    // ------------------------------------------------------------------ 工具

    private String post(String path, Object body, long timeoutMs) {
        String payload;
        try {
            payload = MAPPER.writeValueAsString(body);
        } catch (Exception e) {
            throw new KbModelException(KbModelException.Kind.PARSE_ERROR, "请求序列化失败: " + e.getMessage());
        }
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + path))
                .timeout(Duration.ofMillis(timeoutMs))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (HttpTimeoutException e) {
            throw new KbModelException(KbModelException.Kind.TOTAL_TIMEOUT, "ai-service 超时（" + timeoutMs + "ms）");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new KbModelException(KbModelException.Kind.UPSTREAM_5XX, "调用 ai-service 被中断");
        } catch (Exception e) {
            throw new KbModelException(KbModelException.Kind.UPSTREAM_5XX,
                    "调用 ai-service 失败（" + baseUrl + path + "）: " + e.getMessage());
        }
        if (response.statusCode() != 200) {
            throw new KbModelException(KbModelException.Kind.UPSTREAM_5XX,
                    "ai-service HTTP " + response.statusCode() + " " + abbreviate(response.body()));
        }
        return response.body();
    }

    /** 拆 {@code Result} 外壳：code=1 取 data，否则按 msg 前缀还原故障类型。 */
    private JsonNode unwrap(String body) {
        JsonNode root;
        try {
            root = MAPPER.readTree(body);
        } catch (Exception e) {
            throw new KbModelException(KbModelException.Kind.PARSE_ERROR,
                    "ai-service 响应不是 JSON: " + abbreviate(body));
        }
        if (root.path("code").asInt(0) != 1) {
            String msg = root.path("msg").asText("");
            throw new KbModelException(KbModelException.mine(msg), msg);
        }
        return root.path("data");
    }

    private static List<Long> readLongs(JsonNode array) {
        List<Long> out = new ArrayList<>();
        if (array == null || !array.isArray()) {
            return out;
        }
        for (JsonNode node : array) {
            long id = node.isTextual() ? parseLong(node.asText("")) : node.asLong(Long.MIN_VALUE);
            if (id != Long.MIN_VALUE && id > 0 && !out.contains(id)) {
                out.add(id);
            }
        }
        return out;
    }

    private static long parseLong(String raw) {
        try {
            return Long.parseLong(raw.trim());
        } catch (Exception e) {
            return Long.MIN_VALUE;
        }
    }

    private static KbUsageVO readUsage(JsonNode node) {
        KbUsageVO usage = new KbUsageVO();
        usage.setPromptTokens(node.path("promptTokens").asInt(0));
        usage.setCompletionTokens(node.path("completionTokens").asInt(0));
        usage.setReasoningTokens(node.path("reasoningTokens").asInt(0));
        return usage;
    }

    private static String abbreviate(String raw) {
        if (raw == null) {
            return "";
        }
        String oneLine = raw.replaceAll("\\s+", " ").trim();
        return oneLine.length() <= 200 ? oneLine : oneLine.substring(0, 200) + "…";
    }
}
