package com.example.oa.gateway.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 角色权限解析服务 — Redis 缓存 + system-service HTTP fallback。
 * <p>
 * 权限缓存 Key: role:perms:{roleCode} → JSON List<String>, TTL 30 分钟。
 * 缓存命中直接返回；未命中调 system-service 内部端点查 DB 并回写缓存。
 */
@Service
public class RolePermissionService {

    private static final Logger log = LoggerFactory.getLogger(RolePermissionService.class);
    private static final String KEY_PREFIX = "role:perms:";
    private static final String SCOPE_KEY_PREFIX = "role:scope:";
    private static final Duration TTL = Duration.ofMinutes(30);

    private final ReactiveStringRedisTemplate redisTemplate;
    private final WebClient webClient;
    private final ObjectMapper objectMapper;

    public RolePermissionService(ReactiveStringRedisTemplate redisTemplate,
                                  WebClient.Builder webClientBuilder,
                                  ObjectMapper objectMapper) {
        this.redisTemplate = redisTemplate;
        // system-service 直接 localhost:8081（同一机器，无需走 Nacos 负载均衡）
        this.webClient = webClientBuilder.baseUrl("http://localhost:8081").build();
        this.objectMapper = objectMapper;
    }

    /**
     * 根据角色编码列表解析用户拥有的全部权限。
     *
     * @param roleCodes 角色编码（如 ["admin", "manager"]），可空
     * @return 权限集合 Mono
     */
    public Mono<Set<String>> resolvePermissions(List<String> roleCodes) {
        if (roleCodes == null || roleCodes.isEmpty()) {
            return Mono.just(Set.of());
        }

        List<String> keys = roleCodes.stream()
                .map(rc -> KEY_PREFIX + rc)
                .toList();

        return redisTemplate.opsForValue().multiGet(keys)
                .flatMap(cachedValues -> {
                    Set<String> allPermissions = new LinkedHashSet<>();
                    List<String> missedCodes = new ArrayList<>();

                    for (int i = 0; i < roleCodes.size(); i++) {
                        String cached = cachedValues.get(i);
                        if (cached != null && !cached.isEmpty()) {
                            allPermissions.addAll(parseJsonList(cached));
                        } else {
                            missedCodes.add(roleCodes.get(i));
                        }
                    }

                    if (missedCodes.isEmpty()) {
                        return Mono.just(allPermissions);
                    }

                    log.debug("Redis 缓存未命中 {} 个角色，调 system-service 查 DB: {}", missedCodes.size(), missedCodes);
                    return fetchFromSystemService(missedCodes)
                            .map(fromDb -> {
                                for (String code : missedCodes) {
                                    List<String> perms = fromDb.getOrDefault(code, List.of());
                                    allPermissions.addAll(perms);
                                }
                                return allPermissions;
                            });
                })
                .onErrorResume(ex -> {
                    log.error("权限解析失败（Redis + system-service 均不可用）: {}", ex.getMessage());
                    return Mono.just(Set.of());
                });
    }

    /**
     * 调 system-service 批量查询角色权限，并异步回写 Redis 缓存。
     */
    private Mono<Map<String, List<String>>> fetchFromSystemService(List<String> roleCodes) {
        String query = String.join(",", roleCodes);
        return webClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/internal/roles/permissions")
                        .queryParam("roleCodes", query)
                        .build())
                .retrieve()
                .bodyToMono(JsonNode.class)
                .map(root -> {
                    Map<String, List<String>> result = new LinkedHashMap<>();
                    JsonNode dataNode = root != null ? root.get("data") : null;
                    if (dataNode != null && dataNode.isObject()) {
                        dataNode.fields().forEachRemaining(entry -> {
                            List<String> perms = new ArrayList<>();
                            entry.getValue().forEach(v -> perms.add(v.asText()));
                            result.put(entry.getKey(), perms);
                        });
                    }
                    return result;
                })
                .doOnNext(data -> {
                    // 异步回写 Redis 缓存（不阻塞主流程）
                    List<Mono<Boolean>> writes = new ArrayList<>();
                    for (Map.Entry<String, List<String>> entry : data.entrySet()) {
                        try {
                            String json = objectMapper.writeValueAsString(entry.getValue());
                            writes.add(redisTemplate.opsForValue()
                                    .set(KEY_PREFIX + entry.getKey(), json, TTL));
                        } catch (Exception e) {
                            log.warn("序列化权限失败: {}", entry.getKey(), e);
                        }
                    }
                    Flux.concat(writes).subscribe(
                            ok -> {},
                            err -> log.warn("Redis 缓存回写失败: {}", err.getMessage())
                    );
                });
    }

    @SuppressWarnings("unchecked")
    private List<String> parseJsonList(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<List<String>>() {});
        } catch (Exception e) {
            log.warn("解析权限缓存失败: {}", json, e);
            return List.of();
        }
    }

    // ==================== Scope 解析 ====================

    /**
     * 根据角色编码列表解析用户的数据范围（取最大值）。
     * <p>
     * Scope 缓存 Key: role:scope:{roleCode} → 数值字符串, TTL 30 分钟。
     * 缓存命中直接返回；未命中调 system-service 并回写缓存。
     *
     * @param roleCodes 角色编码列表，可空
     * @return 最大 scope 值 Mono（默认 1）
     */
    public Mono<Integer> resolveScope(List<String> roleCodes) {
        if (roleCodes == null || roleCodes.isEmpty()) {
            return Mono.just(1);
        }

        List<String> keys = roleCodes.stream()
                .map(rc -> SCOPE_KEY_PREFIX + rc)
                .toList();

        return redisTemplate.opsForValue().multiGet(keys)
                .flatMap(cachedValues -> {
                    int[] maxScope = {1};
                    List<String> missedCodes = new ArrayList<>();

                    for (int i = 0; i < roleCodes.size(); i++) {
                        String cached = cachedValues.get(i);
                        if (cached != null && !cached.isEmpty()) {
                            try {
                                maxScope[0] = Math.max(maxScope[0], Integer.parseInt(cached));
                            } catch (NumberFormatException e) {
                                missedCodes.add(roleCodes.get(i));
                            }
                        } else {
                            missedCodes.add(roleCodes.get(i));
                        }
                    }

                    if (missedCodes.isEmpty()) {
                        return Mono.just(maxScope[0]);
                    }

                    log.debug("Redis scope 缓存未命中 {} 个角色，调 system-service 查 DB: {}", missedCodes.size(), missedCodes);
                    return fetchScopesFromSystemService(missedCodes)
                            .map(fromDb -> {
                                for (String code : missedCodes) {
                                    Integer s = fromDb.getOrDefault(code, 1);
                                    maxScope[0] = Math.max(maxScope[0], s);
                                }
                                return maxScope[0];
                            });
                })
                .onErrorResume(ex -> {
                    log.error("Scope 解析失败（Redis + system-service 均不可用）: {}", ex.getMessage());
                    return Mono.just(1);
                });
    }

    /**
     * 调 system-service 批量查询角色 scope，并异步回写 Redis 缓存。
     */
    private Mono<Map<String, Integer>> fetchScopesFromSystemService(List<String> roleCodes) {
        String query = String.join(",", roleCodes);
        return webClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/internal/roles/scopes")
                        .queryParam("roleCodes", query)
                        .build())
                .retrieve()
                .bodyToMono(JsonNode.class)
                .map(root -> {
                    Map<String, Integer> result = new LinkedHashMap<>();
                    JsonNode dataNode = root != null ? root.get("data") : null;
                    if (dataNode != null && dataNode.isObject()) {
                        dataNode.fields().forEachRemaining(entry ->
                                result.put(entry.getKey(), entry.getValue().asInt()));
                    }
                    return result;
                })
                .doOnNext(data -> {
                    // 异步回写 Redis 缓存（不阻塞主流程）
                    List<Mono<Boolean>> writes = new ArrayList<>();
                    data.forEach((code, scope) ->
                            writes.add(redisTemplate.opsForValue()
                                    .set(SCOPE_KEY_PREFIX + code, String.valueOf(scope), TTL)));
                    Flux.concat(writes).subscribe(
                            ok -> {},
                            err -> log.warn("Scope 缓存回写失败: {}", err.getMessage())
                    );
                });
    }
}
