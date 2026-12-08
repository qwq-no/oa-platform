package com.example.oa.business.kb.client;

import com.example.oa.business.kb.support.KbModelException;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * business → ai-service 的 embedding 客户端（B49）。
 * <p>
 * 与 {@code KbModelClientTest} 同口径：用真的本地 HTTP 服务，因为要验的正是
 * HTTP 契约本身（拆批、503 降级、结构不符）。
 */
class KbEmbedClientTest {

    private HttpServer server;
    private String baseUrl;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    private void respond(int status, String body) {
        server.createContext("/kb/embed", exchange -> {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
    }

    private KbEmbedClient client(int batchSize) {
        return new KbEmbedClient(baseUrl, batchSize, 3000, "v1");
    }

    private static List<String> texts(int n) {
        List<String> list = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            list.add("文本-" + i);
        }
        return list;
    }

    @Test
    void 超过批大小的入参按批拆分且保持顺序() {
        List<List<String>> batches = KbEmbedClient.partition(texts(70), 32);
        assertThat(batches).hasSize(3);
        assertThat(batches.get(0)).hasSize(32);
        assertThat(batches.get(1)).hasSize(32);
        assertThat(batches.get(2)).hasSize(6);
        assertThat(batches.get(0).get(0)).isEqualTo("文本-0");
        assertThat(batches.get(2).get(5)).isEqualTo("文本-69");
    }

    @Test
    void 正常返回解析出向量维度与模型名() {
        respond(200, "{\"code\":1,\"data\":{\"vectors\":[[0.1,0.2,0.3],[0.4,0.5,0.6]],"
                + "\"dim\":3,\"model\":\"bge-small-zh-v1.5\",\"version\":\"v1\",\"elapsedMs\":8}}");
        KbEmbedClient.EmbedResult result = client(32).embed(List.of("甲", "乙"));
        assertThat(result.dim()).isEqualTo(3);
        assertThat(result.model()).isEqualTo("bge-small-zh-v1.5");
        assertThat(result.version()).isEqualTo("v1");
        assertThat(result.vectors()).hasSize(2);
        assertThat(result.vectors().get(1)[2]).isEqualTo((float) 0.6, org.assertj.core.data.Offset.offset(1e-6f));
    }

    @Test
    void 模型缺失的503翻成NOT_CONFIGURED让上层退回BM25() {
        respond(503, "{\"code\":0,\"msg\":\"embedding 模型缺失：/x/onnx_model.onnx\"}");
        assertThatThrownBy(() -> client(32).embed(List.of("甲")))
                .isInstanceOf(KbModelException.class)
                .hasMessageContaining("NOT_CONFIGURED")
                .hasMessageContaining("onnx_model.onnx");
    }

    @Test
    void 上游500翻成UPSTREAM_5XX() {
        respond(500, "{\"code\":0,\"msg\":\"服务器内部错误\"}");
        assertThatThrownBy(() -> client(32).embed(List.of("甲")))
                .isInstanceOf(KbModelException.class)
                .hasMessageContaining("UPSTREAM_5XX");
    }

    @Test
    void 返回条数与请求不符时报错而不是错位配对() {
        respond(200, "{\"code\":1,\"data\":{\"vectors\":[[0.1,0.2]],\"dim\":2,\"model\":\"m\",\"version\":\"v1\"}}");
        assertThatThrownBy(() -> client(32).embed(List.of("甲", "乙")))
                .isInstanceOf(KbModelException.class)
                .hasMessageContaining("PARSE_ERROR");
    }

    @Test
    void 空文本不请求服务端直接返回空向量() {
        // 不注册任何 context：真发出去就会失败，能返回空数组即证明没发请求
        assertThat(client(32).embedOne("   ")).isEmpty();
    }
}
