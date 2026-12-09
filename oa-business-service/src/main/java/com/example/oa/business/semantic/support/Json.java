package com.example.oa.business.semantic.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

/**
 * 语义层里 JSON 列的读写（when/then/supersedes、seed.json）。
 * <p>
 * 本库既有做法是把 JSON 列映射成 String 再用 Jackson 解析（见 {@code DocTemplate.fieldMap}），
 * 这里沿用，不引入新的 TypeHandler。
 */
public final class Json {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    /** 键排序后的序列化：判断两条 when 是否"语义等价"要靠它，否则 map 顺序会造成假差异。 */
    private static final ObjectMapper CANON = new ObjectMapper()
            .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);

    private Json() {
    }

    public static ObjectMapper mapper() {
        return MAPPER;
    }

    public static <T> T read(String json, Class<T> type) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return MAPPER.readValue(json, type);
        } catch (Exception e) {
            throw new IllegalStateException("JSON 解析失败: " + json, e);
        }
    }

    public static String write(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("JSON 序列化失败", e);
        }
    }

    /** 键排序 + 紧凑输出，仅用于"等价"比较，不是给人看的。 */
    public static String canonical(Object value) {
        try {
            return CANON.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("JSON 规范化失败", e);
        }
    }
}
