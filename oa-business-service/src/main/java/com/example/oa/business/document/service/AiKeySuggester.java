package com.example.oa.business.document.service;

import com.example.oa.business.feign.DocumentAiClient;
import com.example.oa.common.dto.SuggestKeysRequest;
import com.example.oa.common.dto.SuggestKeysResponse;
import com.example.oa.common.result.Result;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 用 ai-service 给"字典没命中"的中文标签生成英文键（B23）。
 * <p>
 * 三条成本/稳定性约束：
 * <ol>
 *   <li><b>批量</b>：一次最多 6 个标签（B23 返工实测：50 一批时输出会被截断，6 最稳），绝不逐标签调用；</li>
 *   <li><b>缓存</b>：LRU 容量 2000，同标签第二次不再调 AI（未命中的标签也缓存，避免反复白花调用）；</li>
 *   <li><b>降级</b>：AI 不可用/超时/返回异常 → 返回已拿到的部分，调用方识别照常成功。</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiKeySuggester {

    /** 每批标签数：B23 返工从 50 降到 6（模型的 JSON 输出在 6 条以内基本不截断） */
    static final int BATCH_SIZE = 6;
    static final int CACHE_SIZE = 2000;

    private final DocumentAiClient aiClient;

    /** label → keyEn（空串表示"问过了，没有建议"） */
    private final Map<String, String> cache = Collections.synchronizedMap(
            new LinkedHashMap<>(256, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                    return size() > CACHE_SIZE;
                }
            });

    /**
     * 为一批标签取英文键建议。
     *
     * @return label → keyEn；没有建议的标签不会出现在 map 里
     */
    public synchronized Map<String, String> suggest(List<String> labels) {
        Map<String, String> result = new LinkedHashMap<>();
        if (labels == null || labels.isEmpty()) {
            return result;
        }

        List<String> pending = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        int cachedHits = 0;
        for (String raw : labels) {
            String label = raw == null ? null : raw.trim();
            if (label == null || label.isEmpty() || !seen.add(label)) {
                continue;
            }
            if (cache.containsKey(label)) {
                cachedHits++;
                String cached = cache.get(label);
                if (!cached.isEmpty()) {
                    result.put(label, cached);
                }
                continue;
            }
            pending.add(label);
        }
        if (pending.isEmpty()) {
            log.info("AI 键建议：全部命中缓存（{} 个标签），不再调用模型", cachedHits);
            return result;
        }

        int sent = 0;
        Set<String> failed = new LinkedHashSet<>();
        // 已存在的键不必再让模型避让（缓存与字典命中都在前端/识别层处理），这里只控批量
        for (int from = 0; from < pending.size(); from += BATCH_SIZE) {
            List<String> batch = pending.subList(from, Math.min(from + BATCH_SIZE, pending.size()));
            sent += batch.size();
            try {
                SuggestKeysRequest request = new SuggestKeysRequest();
                request.setLabels(new ArrayList<>(batch));
                Result<SuggestKeysResponse> response = aiClient.suggestKeys(request);
                if (response == null || response.getData() == null) {
                    log.warn("AI 键建议返回空响应，本批 {} 个标签没有键", batch.size());
                    failed.addAll(batch);
                    continue;
                }
                for (SuggestKeysResponse.Suggestion suggestion : response.getData().getSuggestions()) {
                    if (suggestion.getLabel() == null || suggestion.getKeyEn() == null) {
                        continue;
                    }
                    result.put(suggestion.getLabel(), suggestion.getKeyEn());
                }
            } catch (Exception e) {
                // 降级：识别照常成功，只是这些标签没有键；异常不缓存，下次还能再试
                log.warn("AI 键建议调用失败（{} 个标签），本次跳过: {}", batch.size(), e.getMessage());
                failed.addAll(batch);
            }
        }

        // 只有拿到建议的标签才写缓存；没建议的也写空串，避免同一批每次重问；
        // 调用失败的标签不写缓存，留一次重试机会
        for (String label : pending) {
            if (!failed.contains(label)) {
                cache.put(label, result.getOrDefault(label, ""));
            }
        }
        log.info("AI 键建议：送 {} 个标签（缓存命中 {}），采纳 {} 个", sent, cachedHits, result.size());
        return result;
    }

    /** 测试与运维用：清空缓存 */
    public void clearCache() {
        cache.clear();
    }
}
