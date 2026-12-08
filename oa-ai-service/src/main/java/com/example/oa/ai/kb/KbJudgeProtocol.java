package com.example.oa.ai.kb;

import com.example.oa.common.dto.KbJudgeResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 判定输出协议（B48）：{@code {"v":[[序号,1,0.92,"理由"]]}}。
 * <p>
 * 沿用 B36 的紧凑数组思路——不进数组的键、不回 label、不回 chunkId 原文：
 * 序号 + 0/1 + 分数 + 短理由，20 条也只要 300 token 上下。
 * <p>
 * 清洗规则（越界序号、重复序号、缺列一律丢弃）放在这里而不是控制器，因为它是纯函数：
 * 模型输出被截断时最容易出"只回了一半"和"数组没闭合"，这两类必须能被单测直接喂进去。
 */
public final class KbJudgeProtocol {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /**
     * 任务书公式 {@code clamp(80 + 24×n, 300, 900)}。
     * <p>
     * B48 实测：{@code deepseek-flash} 默认开思考，思考 token 与正文共用 {@code max_tokens}，
     * 300/900 的预算会被 reasoning 全部吃掉（思考 469/1441 字，正文 0 字，finish_reason=length）。
     * 所以判定<b>必须关思考</b>（{@code thinking.type=disabled}），关掉后同样的预算够用且更快。
     */
    public static final int BASE_TOKENS = 80;
    public static final int TOKENS_PER_ITEM = 24;
    public static final int MIN_TOKENS = 300;
    public static final int MAX_TOKENS = 900;

    private static final int MAX_REASON = 20;

    private KbJudgeProtocol() {
    }

    public static int maxTokensFor(int itemCount) {
        int wanted = BASE_TOKENS + TOKENS_PER_ITEM * Math.max(1, itemCount);
        return Math.min(MAX_TOKENS, Math.max(MIN_TOKENS, wanted));
    }

    /**
     * @param content  模型正文
     * @param chunkIds 请求里各条的 chunkId（下标即序号）
     * @throws IllegalArgumentException 输出不是完整 JSON（上层据此整批判 false）
     */
    public static List<KbJudgeResponse.Verdict> parse(String content, List<Long> chunkIds) {
        JsonNode root;
        try {
            root = MAPPER.readTree(content);
        } catch (Exception e) {
            throw new IllegalArgumentException("模型输出不是完整 JSON: " + e.getMessage(), e);
        }
        if (root == null || !root.isObject()) {
            throw new IllegalArgumentException("模型输出不是 JSON 对象");
        }
        JsonNode rows = root.path("v");
        if (!rows.isArray()) {
            // 合法 JSON 却没有 v：当成"这批没有判定"（重试也拿不到，省一次调用）
            return List.of();
        }
        Map<Integer, KbJudgeResponse.Verdict> byIndex = new LinkedHashMap<>();
        for (JsonNode row : rows) {
            if (!row.isArray() || row.size() < 3) {
                continue;
            }
            int index = row.get(0).asInt(-1);
            if (index < 0 || index >= chunkIds.size() || byIndex.containsKey(index)) {
                continue;
            }
            KbJudgeResponse.Verdict verdict = new KbJudgeResponse.Verdict();
            verdict.setChunkId(chunkIds.get(index));
            verdict.setRelevant(row.get(1).asInt(0) == 1);
            verdict.setScore(round2(clamp01(row.get(2).asDouble(0))));
            verdict.setReason(truncate(row.size() > 3 ? row.get(3).asText("") : "", MAX_REASON));
            byIndex.put(index, verdict);
        }
        return new ArrayList<>(byIndex.values());
    }

    static double clamp01(double score) {
        if (Double.isNaN(score)) {
            return 0d;
        }
        return Math.max(0d, Math.min(1d, score));
    }

    static double round2(double value) {
        return Math.round(value * 100d) / 100d;
    }

    static String truncate(String s, int max) {
        if (s == null) {
            return "";
        }
        String oneLine = s.replaceAll("\\s+", " ").trim();
        return oneLine.length() <= max ? oneLine : oneLine.substring(0, max);
    }
}
