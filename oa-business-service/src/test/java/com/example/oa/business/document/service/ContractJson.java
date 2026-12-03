package com.example.oa.business.document.service;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 契约快照比较器：一处实现，07 的最小快照与 09 的真实形态快照共用。
 * <p>
 * 比较分两步：
 * <ol>
 *   <li>值——数字按"去尾零的十进制字符串"比，{@code 10.000} 与 {@code 1E+1} 视为相等；</li>
 *   <li>键集——递归到每个对象、每个数组元素，按 {@code 路径 -> 排序后的键列表} 比，
 *       多一个少一个都能直接看出是哪个路径的哪个键。</li>
 * </ol>
 */
final class ContractJson {

    private ContractJson() {
    }

    /** 两棵树"值 + 全路径键集"都一致即通过，失败信息里带具体路径 */
    static void assertSnapshot(JsonNode expected, JsonNode actual) {
        assertThat(normalize(actual)).isEqualTo(normalize(expected));
        assertThat(keySets(actual)).isEqualTo(keySets(expected));
    }

    /** 数字统一成去尾零的十进制字符串，避免 10.000 与 1E+1 的表示差异干扰键值对比 */
    static Object normalize(JsonNode n) {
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

    /** 一个节点的键，排序后返回（键序不是契约的一部分） */
    static List<String> keys(JsonNode node) {
        List<String> out = new ArrayList<>();
        node.fieldNames().forEachRemaining(out::add);
        out.sort(String::compareTo);
        return out;
    }

    /** 递归收集 {@code 路径 -> "键1,键2,..."}，用于逐层比较键集 */
    static Map<String, String> keySets(JsonNode node) {
        Map<String, String> out = new LinkedHashMap<>();
        collect(node, "$", out);
        return out;
    }

    private static void collect(JsonNode node, String path, Map<String, String> out) {
        if (node.isObject()) {
            out.put(path, String.join(",", keys(node)));
            node.fieldNames().forEachRemaining(k -> collect(node.get(k), path + "." + k, out));
        } else if (node.isArray()) {
            for (int i = 0; i < node.size(); i++) {
                collect(node.get(i), path + "[" + i + "]", out);
            }
        }
    }
}
