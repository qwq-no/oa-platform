package com.example.oa.business.kb.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * SSE 事件写出（B48 第六章协议）。
 * <p>
 * 为什么把"拼载荷"和"发送"分开：{@code SseEmitter} 不能直接单测，而事件协议是前端（51）
 * 要按字面对接的东西，必须能被固定下来。所以这里只负责把 {@code {type, ...payload}}
 * 序列化成 JSON，SSE 的 {@code data:} 前缀交给传输层（Spring 的 {@code SseEmitter.event().data()}
 * 会自己加，我们再加一次就会写出 {@code data:data: {...}}——B48 自测时踩过）。
 * <p>
 * 顺序由调用方保证（问答流程是单线程顺序推的）；本类只做两件事：
 * {@code type} 永远在 JSON 第一个键（前端可以先判 type 再解其它字段），发送失败不抛异常
 * （客户端断开是正常事件，不该把整轮问答打断）。
 */
@Slf4j
public class KbEventStream {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** 传输抽象：生产是 SseEmitter，测试是内存列表；入参是 JSON 载荷（不含 data: 前缀） */
    public interface Sink {
        void write(String json);
    }

    private final Sink sink;

    public KbEventStream(Sink sink) {
        this.sink = sink;
    }

    /** 绑定到 Spring 的 SseEmitter；客户端断开后 send 会抛 IOException，这里吞掉并记一行。 */
    public static KbEventStream forEmitter(SseEmitter emitter) {
        return new KbEventStream(json -> {
            try {
                emitter.send(SseEmitter.event().data(json, MediaType.TEXT_PLAIN));
            } catch (Exception e) {
                log.info("SSE 发送失败（客户端可能已断开）: {}", e.getMessage());
            }
        });
    }

    /**
     * 推一个事件。
     *
     * @param type    协议里的 type：stage/trace/verdict/reasoning/answer/sources/done/error
     * @param payload 其余字段，可为 null
     */
    public void event(String type, Map<String, Object> payload) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", type);
        if (payload != null) {
            body.putAll(payload);
        }
        try {
            sink.write(MAPPER.writeValueAsString(body));
        } catch (Exception e) {
            // 序列化失败只可能是我们自己塞了不可序列化的对象，不该影响主流程
            log.warn("SSE 事件序列化失败（type={}）: {}", type, e.getMessage());
        }
    }

    public void event(String type) {
        event(type, null);
    }
}
