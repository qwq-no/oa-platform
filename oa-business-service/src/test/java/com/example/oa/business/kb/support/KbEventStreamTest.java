package com.example.oa.business.kb.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * SSE 载荷（B48 第六章协议）。
 * <p>
 * 前端（51）按字面对接这套帧，所以这里钉住：JSON 第一个键是 {@code type}
 * （先判类型再解其它字段）、协议顺序可复现。
 * <p>
 * {@code data:} 前缀不在这里——它由 {@code SseEmitter.event().data()} 加，
 * 我们再拼一次会写出 {@code data:data:}（B48 自测踩过），线格式由端到端 curl 证据覆盖。
 */
class KbEventStreamTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void 载荷是JSON且type是第一个键() throws Exception {
        List<String> frames = new ArrayList<>();
        KbEventStream stream = new KbEventStream(frames::add);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("stage", "retrieve");
        payload.put("status", "start");
        stream.event("stage", payload);

        assertThat(frames).hasSize(1);
        JsonNode node = MAPPER.readTree(frames.get(0));
        assertThat(node.fieldNames().next()).isEqualTo("type");
        assertThat(node.path("type").asText()).isEqualTo("stage");
        assertThat(node.path("stage").asText()).isEqualTo("retrieve");
        // 载荷本身不能带 data: 前缀，否则 Spring 再拼一次就成 data:data:
        assertThat(frames.get(0)).doesNotStartWith("data:");
    }

    @Test
    void 无载荷事件也能序列化() throws Exception {
        List<String> frames = new ArrayList<>();
        new KbEventStream(frames::add).event("done");

        JsonNode node = MAPPER.readTree(frames.get(0));
        assertThat(node.path("type").asText()).isEqualTo("done");
        assertThat(node.size()).isEqualTo(1);
    }

    @Test
    void 按协议顺序推事件时帧序列与文档一致() throws Exception {
        List<String> frames = new ArrayList<>();
        KbEventStream stream = new KbEventStream(frames::add);

        stream.event("stage", Map.of("stage", "retrieve", "status", "start"));
        stream.event("stage", Map.of("stage", "retrieve", "status", "done"));
        stream.event("verdict", Map.of("items", List.of()));
        stream.event("trace", Map.of("items", List.of()));
        stream.event("stage", Map.of("stage", "generate", "status", "start"));
        stream.event("answer", Map.of("delta", "一类城市每晚 600 元[1]"));
        stream.event("sources", Map.of("items", List.of()));
        stream.event("done", Map.of("refused", false));

        List<String> types = new ArrayList<>();
        for (String frame : frames) {
            types.add(MAPPER.readTree(frame).path("type").asText());
        }
        assertThat(types).containsExactly(
                "stage", "stage", "verdict", "trace", "stage", "answer", "sources", "done");
    }
}
