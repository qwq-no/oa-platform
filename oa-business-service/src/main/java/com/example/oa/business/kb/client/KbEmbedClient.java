package com.example.oa.business.kb.client;

import com.example.oa.business.kb.support.KbModelException;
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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 调 ai-service 的 `/kb/embed`（B49）。
 * <p>
 * 三件事只有这层做：
 * <ul>
 *   <li><b>拆批</b>：服务端一批最多 32 条，导入 178 块要拆 6 批；</li>
 *   <li><b>压平</b>：把 N 批结果按原顺序拼回一个 list（批之间不重排）；</li>
 *   <li><b>把失败翻成 {@link KbModelException}</b>：上层据此决定"退回 BM25"而不是抛 500。</li>
 * </ul>
 * 失败一律不重试：embedding 是可选增强，重试只会把一次导入从 2 秒拖到 10 秒。
 */
@Slf4j
@Service
public class KbEmbedClient {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final String baseUrl;
    private final int batchSize;
    private final long timeoutMs;
    private final String version;
    private final HttpClient http;

    public KbEmbedClient(@Value("${kb.ai.base-url:http://localhost:8083}") String baseUrl,
                         @Value("${kb.retrieval.embed-batch:32}") int batchSize,
                         @Value("${kb.retrieval.embed-timeout-ms:8000}") long timeoutMs,
                         @Value("${kb.retrieval.embed-version:v1}") String version) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.batchSize = Math.max(1, Math.min(batchSize, 32));
        this.timeoutMs = timeoutMs;
        this.version = version;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(Math.min(3000, timeoutMs)))
                .build();
    }

    /** 当前生效的向量版本（检索只认这个版本的行）。 */
    public String version() {
        return version;
    }

    public record EmbedResult(List<float[]> vectors, int dim, String model, String version) {
    }

    /** 单条编码（查询时用），空文本直接返回零向量，不打服务端。 */
    public float[] embedOne(String text) {
        if (text == null || text.isBlank()) {
            return new float[0];
        }
        return embed(List.of(text)).vectors().get(0);
    }

    /**
     * 批量编码，按 {@code batchSize} 拆批后顺序拼回。
     *
     * @throws KbModelException 任一批失败（ai 未起、模型缺失、返回结构不符）
     */
    public EmbedResult embed(List<String> texts) {
        if (texts == null || texts.isEmpty()) {
            return new EmbedResult(List.of(), 0, null, version);
        }
        List<float[]> vectors = new ArrayList<>(texts.size());
        int dim = 0;
        String model = null;
        for (List<String> batch : partition(texts, batchSize)) {
            JsonNode data = unwrap(post(batch));
            JsonNode array = data.path("vectors");
            if (!array.isArray() || array.size() != batch.size()) {
                throw new KbModelException(KbModelException.Kind.PARSE_ERROR,
                        "embedding 返回条数不符：期望 " + batch.size() + "，实际 " + array.size());
            }
            for (JsonNode node : array) {
                float[] vector = new float[node.size()];
                for (int i = 0; i < vector.length; i++) {
                    vector[i] = (float) node.get(i).asDouble();
                }
                if (dim == 0) {
                    dim = vector.length;
                } else if (vector.length != dim) {
                    throw new KbModelException(KbModelException.Kind.PARSE_ERROR,
                            "embedding 维度不一致：" + dim + " vs " + vector.length);
                }
                vectors.add(vector);
            }
            if (model == null) {
                model = data.path("model").asText(null);
            }
        }
        return new EmbedResult(vectors, dim, model, version);
    }

    private JsonNode post(List<String> batch) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("texts", batch);
        String json;
        try {
            json = MAPPER.writeValueAsString(body);
        } catch (Exception e) {
            throw new KbModelException(KbModelException.Kind.PARSE_ERROR, "embedding 入参序列化失败");
        }
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/kb/embed"))
                .timeout(Duration.ofMillis(timeoutMs))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new KbModelException(KbModelException.Kind.UPSTREAM_5XX, "embedding 请求被中断");
        } catch (Exception e) {
            throw new KbModelException(KbModelException.Kind.UPSTREAM_5XX,
                    "embedding 请求失败：" + describe(e));
        }
        if (response.statusCode() == 503) {
            throw new KbModelException(KbModelException.Kind.NOT_CONFIGURED,
                    "embedding 模型不可用：" + msg(response.body()));
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new KbModelException(KbModelException.Kind.UPSTREAM_5XX,
                    "embedding 返回 HTTP " + response.statusCode() + "：" + msg(response.body()));
        }
        try {
            JsonNode root = MAPPER.readTree(response.body());
            if (root.path("code").asInt(0) != 1) {
                throw new KbModelException(KbModelException.Kind.UPSTREAM_5XX,
                        "embedding 业务失败：" + root.path("msg").asText(""));
            }
            return root.path("data");
        } catch (KbModelException e) {
            throw e;
        } catch (Exception e) {
            throw new KbModelException(KbModelException.Kind.PARSE_ERROR,
                    "embedding 响应解析失败：" + e.getMessage());
        }
    }

    /** 连接失败的 message 常是 null，带上异常类型才看得出是"没起"还是"超时"。 */
    private static String describe(Exception e) {
        String message = e.getMessage();
        return e.getClass().getSimpleName() + (message == null || message.isBlank() ? "" : "：" + message);
    }

    private static String msg(String body) {        try {
            JsonNode root = MAPPER.readTree(body);
            String msg = root.path("msg").asText("");
            return msg.isEmpty() ? String.valueOf(body) : msg;
        } catch (Exception e) {
            return String.valueOf(body);
        }
    }

    /** 按固定大小切分，保持顺序；空列表返回空。 */
    static List<List<String>> partition(List<String> texts, int size) {
        List<List<String>> batches = new ArrayList<>();
        int step = Math.max(1, size);
        for (int i = 0; i < texts.size(); i += step) {
            batches.add(texts.subList(i, Math.min(texts.size(), i + step)));
        }
        return batches;
    }

    private static JsonNode unwrap(JsonNode data) {
        return data == null ? MAPPER.createObjectNode() : data;
    }
}
