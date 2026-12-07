package com.example.oa.business.document.service;

import com.example.oa.business.document.entity.DocFieldDict;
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
 * 用 ai-service 给"字典没命中"的标签生成字段键（B23 / B36）。
 * <p>
 * 三条成本/稳定性约束：
 * <ol>
 *   <li><b>批量</b>：一次最多 6 个标签（B23 返工实测：50 一批时输出会被截断，6 最稳），绝不逐标签调用；</li>
 *   <li><b>缓存</b>：LRU 容量 2000；没建议的"负缓存"只留 {@value #NEGATIVE_TTL_MS}ms（一天），
 *       避免"当时没建议"永久钉死；缓存键带模板字典版本，字典一改就自动失效（B36）；</li>
 *   <li><b>降级</b>：AI 不可用/超时/返回异常 → 返回已拿到的部分，调用方识别照常成功。</li>
 * </ol>
 * B36 起把模板<b>已有键</b>（上限 200）一起送下去：模型知道要避让哪些键，
 * 减少 B27 实测过的键名漂移（{@code vesselName} vs {@code vessel}）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiKeySuggester {

    /** 每批标签数：B23 返工从 50 降到 6（模型的 JSON 输出在 6 条以内基本不截断） */
    static final int BATCH_SIZE = 6;
    static final int CACHE_SIZE = 2000;

    /** 负缓存（模型明确没有给建议）只留一天 */
    static final long NEGATIVE_TTL_MS = 24L * 60 * 60 * 1000;

    /** 送给模型的已有键上限 */
    static final int MAX_EXISTING_KEYS = 200;

    private final DocumentAiClient aiClient;
    private final DocFieldDictService dictService;

    /** {@code dictVersion|label} → 建议（空串表示"问过了，没有建议"） */
    private final Map<String, Cached> cache = Collections.synchronizedMap(
            new LinkedHashMap<>(256, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Cached> eldest) {
                    return size() > CACHE_SIZE;
                }
            });

    /** @param key 建议的键；空串表示模型没给 @param at 写入时间（负缓存判过期用） */
    private record Cached(String key, long at) {
    }

    /** 模板字典快照：已有键 + 版本号（行数与内容校验和），一次查询两用 */
    private record DictSnapshot(List<String> keys, String version) {
        static final DictSnapshot EMPTY = new DictSnapshot(List.of(), "empty");
    }

    /**
     * 为一批标签取字段键建议。
     *
     * @param templateId 模板 id（可空：空时用空字典、版本固定）
     * @return label → key；没有建议的标签不会出现在 map 里
     */
    public synchronized Map<String, String> suggest(Long templateId, List<String> labels) {
        Map<String, String> result = new LinkedHashMap<>();
        if (labels == null || labels.isEmpty()) {
            return result;
        }
        DictSnapshot dict = snapshot(templateId);

        List<String> pending = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        int cachedHits = 0;
        long now = System.currentTimeMillis();
        for (String raw : labels) {
            String label = raw == null ? null : raw.trim();
            if (label == null || label.isEmpty() || !seen.add(label)) {
                continue;
            }
            String cacheKey = dict.version() + "|" + label;
            Cached cached = cache.get(cacheKey);
            if (cached != null && !expired(cached, now)) {
                cachedHits++;
                if (!cached.key().isEmpty()) {
                    result.put(label, cached.key());
                }
                continue;
            }
            if (cached != null) {
                cache.remove(cacheKey);
            }
            pending.add(label);
        }
        if (pending.isEmpty()) {
            log.info("AI 键建议：全部命中缓存（{} 个标签），不再调用模型", cachedHits);
            return result;
        }

        int sent = 0;
        Set<String> failed = new LinkedHashSet<>();
        for (int from = 0; from < pending.size(); from += BATCH_SIZE) {
            List<String> batch = pending.subList(from, Math.min(from + BATCH_SIZE, pending.size()));
            sent += batch.size();
            try {
                SuggestKeysRequest request = new SuggestKeysRequest();
                request.setLabels(new ArrayList<>(batch));
                request.setExistingKeys(new ArrayList<>(dict.keys()));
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

        // 只有拿到建议的标签才写缓存；没建议的也写空串（负缓存，一天过期）；
        // 调用失败的标签不写缓存，留一次重试机会
        long storedAt = System.currentTimeMillis();
        for (String label : pending) {
            if (!failed.contains(label)) {
                cache.put(dict.version() + "|" + label,
                        new Cached(result.getOrDefault(label, ""), storedAt));
            }
        }
        log.info("AI 键建议：送 {} 个标签（缓存命中 {}，已有键 {}），采纳 {} 个",
                sent, cachedHits, dict.keys().size(), result.size());
        return result;
    }

    /** 负缓存过期；有建议的正缓存不设过期（键名不会"变旧"） */
    private static boolean expired(Cached entry, long now) {
        return entry.key().isEmpty() && now - entry.at() > NEGATIVE_TTL_MS;
    }

    /**
     * 模板字典快照：版本 = 行数 + 内容校验和。
     * <p>
     * 不用 {@code updatedAt}（表里没有这一列）：行数加内容校验和已经能覆盖"增删改"三种变化，
     * 而字典正是这三件事都会改变键名建议的那张表。
     */
    private DictSnapshot snapshot(Long templateId) {
        if (templateId == null) {
            return DictSnapshot.EMPTY;
        }
        List<DocFieldDict> rows;
        try {
            rows = dictService.list(templateId, null);
        } catch (Exception e) {
            log.warn("读取模板 {} 的字典失败，按空字典处理: {}", templateId, e.getMessage());
            return DictSnapshot.EMPTY;
        }
        List<String> keys = new ArrayList<>();
        int checksum = 7;
        for (DocFieldDict row : rows) {
            if (row == null) {
                continue;
            }
            if (row.getFieldKey() != null && !row.getFieldKey().isBlank()
                    && keys.size() < MAX_EXISTING_KEYS && !keys.contains(row.getFieldKey().trim())) {
                keys.add(row.getFieldKey().trim());
            }
            checksum = 31 * checksum + (row.getFieldKey() == null ? 0 : row.getFieldKey().hashCode());
            checksum = 31 * checksum + (row.getLabel() == null ? 0 : row.getLabel().hashCode());
            checksum = 31 * checksum + (row.getSynonyms() == null ? 0 : row.getSynonyms().hashCode());
        }
        return new DictSnapshot(List.copyOf(keys), rows.size() + "-" + Integer.toHexString(checksum));
    }

    /** 测试与运维用：清空缓存 */
    public void clearCache() {
        cache.clear();
    }
}

