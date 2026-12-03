package com.example.oa.business.document.service;

import com.example.oa.business.document.entity.DocSealSchemeItem;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 方案 JSON 的契约快照。
 * <p>
 * 快照里的键就是前端可以依赖的全部键：多一个、少一个都要红。
 * 特别是 {@code xPct/yPct}——Lombok 的 {@code getXPct} 会把它序列化成 {@code xpct}，
 * 这个测试就是防止那次回归重演。
 */
class SealSchemeContractTest {

    private static final Path SNAPSHOT = Path.of("src/test/resources/contract/seal-scheme.json");

    private final ObjectMapper mapper = new ObjectMapper()
            .setSerializationInclusion(JsonInclude.Include.NON_NULL)
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);

    /** 与快照同值的最小形态：一个方案 + 一个普通章 */
    private Map<String, Object> sample() {
        DocSealSchemeItem item = new DocSealSchemeItem();
        item.setSealId(1L);
        item.setPage(1);
        item.setPosX(new BigDecimal("10.000"));
        item.setPosY(new BigDecimal("10.000"));
        item.setDiameterPct(new BigDecimal("20.000"));
        item.setDiameterMm(new BigDecimal("42.0"));
        item.setOpacity(new BigDecimal("0.9"));
        item.setRidge(0);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", 1L);
        body.put("templateId", 12L);
        body.put("name", "snapshot");
        body.put("items", List.of(item));
        return body;
    }

    @Test
    void 方案JSON与快照逐键一致() throws Exception {
        JsonNode expected = mapper.readTree(Files.readString(SNAPSHOT));
        JsonNode actual = mapper.valueToTree(sample());

        // 先比整体（键 + 值；数字按数值比，忽略 10.000 与 1E+1 的写法差异），
        // 再单独比键集合，失败时能直接看出多/少哪个键
        assertThat(normalize(actual)).isEqualTo(normalize(expected));
        assertThat(keys(actual)).isEqualTo(keys(expected));
        assertThat(keys(actual.get("items").get(0)))
                .isEqualTo(keys(expected.get("items").get(0)));
    }

    @Test
    void 键名必须是xPct而不是Lombok推断的xpct() throws Exception {
        String json = mapper.writeValueAsString(mapper.valueToTree(sample()));

        assertThat(json).contains("\"xPct\"").contains("\"yPct\"");
        assertThat(json).doesNotContain("\"xpct\"").doesNotContain("\"ypct\"");
    }

    /** 数字统一成去尾零的十进制字符串，避免 10.000 与 1E+1 的表示差异干扰键值对比 */
    private Object normalize(JsonNode n) {
        if (n.isObject()) {
            Map<String, Object> m = new LinkedHashMap<>();
            n.fieldNames().forEachRemaining(k -> m.put(k, normalize(n.get(k))));
            return m;
        }
        if (n.isArray()) {
            List<Object> list = new ArrayList<>();
            n.forEach(x -> list.add(normalize(x)));
            return list;
        }
        if (n.isNumber()) {
            return n.decimalValue().stripTrailingZeros().toPlainString();
        }
        return n.asText();
    }

    private List<String> keys(JsonNode node) {
        List<String> out = new ArrayList<>();
        node.fieldNames().forEachRemaining(out::add);
        // 键序不是契约的一部分，比之前排一下
        out.sort(String::compareTo);
        return out;
    }
}
