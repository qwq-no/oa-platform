package com.example.oa.business.kb.client;

import com.example.oa.business.kb.support.KbModelException;
import com.example.oa.common.dto.KbAnswerRequest;
import com.example.oa.common.dto.KbJudgeRequest;
import com.example.oa.common.dto.KbJudgeResponse;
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
 * business → ai-service 的问答客户端（B48）。
 * <p>
 * 用一个真的本地 HTTP 服务而不是 mock：这条链路的三个关键行为（流式逐帧读、
 * 首 token 超时、截断错误还原）都发生在 HTTP 层，mock 掉就什么都没验到。
 * 注意 {@code HttpServer} 是 JDK 自带（{@code jdk.httpserver}），不引新依赖。
 */
class KbModelClientTest {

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

    private void respond(String path, String body, String contentType) {
        server.createContext(path, exchange -> {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", contentType);
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
    }

    private KbModelClient client(long firstTokenMs) {
        return new KbModelClient(baseUrl, firstTokenMs, 3000, 3000);
    }

    @Test
    void 判定结果按Result外壳解开() {
        respond("/kb/judge", "{\"code\":1,\"msg\":null,\"data\":{\"verdicts\":["
                + "{\"chunkId\":12,\"relevant\":true,\"score\":0.9,\"reason\":\"住宿上限\"},"
                + "{\"chunkId\":13,\"relevant\":false,\"score\":0.1,\"reason\":\"报销流程\"}],"
                + "\"promptTokens\":800,\"completionTokens\":40}}", "application/json");

        KbJudgeRequest request = new KbJudgeRequest();
        request.setQuestion("住宿超标怎么办");
        KbJudgeRequest.Item item = new KbJudgeRequest.Item();
        item.setChunkId(12L);
        item.setContent("住宿费超出标准的部分不予报销。");
        request.getItems().add(item);

        KbJudgeResponse response = client(1000).judge(request);

        assertThat(response.getVerdicts()).hasSize(2);
        assertThat(response.getVerdicts().get(0).getChunkId()).isEqualTo(12L);
        assertThat(response.getVerdicts().get(0).isRelevant()).isTrue();
        assertThat(response.getVerdicts().get(1).isRelevant()).isFalse();
    }

    @Test
    void 截断错误按前缀还原成可识别类型() {
        respond("/kb/answer", "{\"code\":0,\"msg\":\"TRUNCATED_EMPTY: 输出被截断且正文为空\",\"data\":null}",
                "application/json");

        assertThatThrownBy(() -> client(1000).answer(new KbAnswerRequest()))
                .isInstanceOf(KbModelException.class)
                .satisfies(e -> assertThat(((KbModelException) e).getKind())
                        .isEqualTo(KbModelException.Kind.TRUNCATED_EMPTY));
    }

    @Test
    void 流式逐帧转发并把done里的引用与用量带回来() {
        String body = "data: {\"type\":\"reasoning\",\"delta\":\"先看材料1\"}\n\n"
                + "data: {\"type\":\"answer\",\"delta\":\"一类城市每晚\"}\n\n"
                + "data: {\"type\":\"answer\",\"delta\":\"600 元[1]\"}\n\n"
                + "data: {\"type\":\"done\",\"citations\":[12],\"refused\":false,"
                + "\"promptTokens\":812,\"completionTokens\":210,\"reasoningTokens\":96,"
                + "\"finishReason\":\"stop\"}\n\n";
        respond("/kb/answer", body, "text/event-stream");

        List<String> deltas = new ArrayList<>();
        KbModelClient.StreamOutcome outcome = client(1000).answerStream(new KbAnswerRequest(),
                delta -> deltas.add(delta.reasoning() + "|" + delta.content()));

        assertThat(outcome.ok()).isTrue();
        assertThat(outcome.text()).isEqualTo("一类城市每晚600 元[1]");
        assertThat(outcome.citations()).containsExactly(12L);
        assertThat(outcome.usage().getPromptTokens()).isEqualTo(812);
        assertThat(outcome.usage().getReasoningTokens()).isEqualTo(96);
        assertThat(outcome.finishReason()).isEqualTo("stop");
        assertThat(deltas).containsExactly("先看材料1|", "|一类城市每晚", "|600 元[1]");
    }

    @Test
    void 首token迟迟不来时按时限返回可识别错误() {
        server.createContext("/kb/answer", exchange -> {
            try {
                Thread.sleep(800L);
                byte[] bytes = "data: {\"type\":\"done\"}\n\n".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, bytes.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(bytes);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (IOException ignored) {
                // 客户端已经取消，写失败是预期
            } finally {
                exchange.close();
            }
        });

        long start = System.currentTimeMillis();
        KbModelClient.StreamOutcome outcome = client(150).answerStream(new KbAnswerRequest(), delta -> {
        });

        assertThat(outcome.ok()).isFalse();
        assertThat(outcome.failure()).isEqualTo(KbModelException.Kind.FIRST_TOKEN_TIMEOUT);
        // 不能等满上游那 800ms 才返回
        assertThat(System.currentTimeMillis() - start).isLessThan(700L);
    }
}
