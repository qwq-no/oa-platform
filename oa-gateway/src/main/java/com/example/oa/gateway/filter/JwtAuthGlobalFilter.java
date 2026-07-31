package com.example.oa.gateway.filter;

import com.example.oa.common.utils.JwtUtil;
import com.example.oa.gateway.config.AuthProperties;
import com.example.oa.gateway.service.RolePermissionService;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

/**
 * Gateway 全局 JWT 鉴权过滤器。
 * <p>
 * 职责：
 * <ol>
 *   <li>CORS 预检 & 白名单路径 → 直接放行</li>
 *   <li>解析 Authorization: Bearer &lt;token&gt; → JWT Claims → Roles</li>
 *   <li>调 RolePermissionService 动态解析角色权限（Redis 缓存 → system-service DB fallback）</li>
 *   <li>路径权限校验（第一层粗粒度）</li>
 *   <li>写入 Header（X-User-Id, X-Employee-Id, X-User-Roles, X-User-Permissions）转发下游</li>
 * </ol>
 * <p>
 * 下游服务只需从 Header 读取，无需再次解析 JWT。
 */
@Slf4j
@Component
public class JwtAuthGlobalFilter implements GlobalFilter, Ordered {

    private final JwtUtil jwtUtil;
    private final AuthProperties authProperties;
    private final RolePermissionService rolePermissionService;
    private final AntPathMatcher pathMatcher = new AntPathMatcher();

    public JwtAuthGlobalFilter(JwtUtil jwtUtil, AuthProperties authProperties,
                                RolePermissionService rolePermissionService) {
        this.jwtUtil = jwtUtil;
        this.authProperties = authProperties;
        this.rolePermissionService = rolePermissionService;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        // CORS 预检放行
        if ("OPTIONS".equalsIgnoreCase(exchange.getRequest().getMethod().name())) {
            return chain.filter(exchange);
        }

        String path = exchange.getRequest().getURI().getPath();

        // 白名单放行
        if (isWhitelisted(path)) {
            return chain.filter(exchange);
        }

        // 提取 Token
        String auth = exchange.getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (auth == null || !auth.startsWith("Bearer ")) {
            log.debug("Gateway 鉴权拒绝: {} {} — 缺少 Authorization Header",
                    exchange.getRequest().getMethod().name(), path);
            return write401(exchange, "Missing or invalid Authorization header");
        }

        String token = auth.substring(7).trim();
        if (token.isEmpty()) {
            return write401(exchange, "Empty token");
        }

        // 同步解析 JWT（失败直接返回 401）
        final Claims claims;
        try {
            claims = jwtUtil.parseToken(token);
        } catch (ExpiredJwtException e) {
            return write401(exchange, "Token expired");
        } catch (JwtException | IllegalArgumentException e) {
            return write401(exchange, "Token invalid");
        }

        String userId = claims.get("UserId", String.class);
        if (userId == null || userId.isBlank()) {
            return write401(exchange, "UserId missing in token");
        }

        String employeeId = claims.get("EmployeeId", String.class);

        @SuppressWarnings("unchecked")
        List<String> roles = claims.get("Roles", List.class);

        String method = exchange.getRequest().getMethod().name();

        // 异步解析权限和 scope（Redis → system-service DB fallback），并行获取
        return Mono.zip(
                        rolePermissionService.resolvePermissions(roles),
                        rolePermissionService.resolveScope(roles)
                )
                .flatMap(tuple -> {
                    Set<String> permissions = tuple.getT1();
                    int scope = tuple.getT2();

                    // === 第一层：Gateway 路径权限校验 ===
                    String required = findRequiredPermission(method, path);
                    if (required != null && !permissions.contains(required)) {
                        return write403(exchange, "缺少权限: " + required);
                    }

                    log.debug("Gateway 鉴权通过: {} {} → 转发下游 (userId={}, permissions={}, scope={})",
                            method, path, userId, permissions.size(), scope);

                    // 构建带 Header 的新请求，透传给下游
                    ServerHttpRequest mutated = exchange.getRequest().mutate()
                            .header("X-Authenticated", "true")
                            .header("X-User-Id", userId)
                            .header("X-Employee-Id", employeeId != null ? employeeId : "")
                            .header("X-User-Roles", String.join(",", roles != null ? roles : List.of()))
                            .header("X-User-Permissions", String.join(",", permissions))
                            .header("X-User-Scope", String.valueOf(scope))
                            .build();

                    return chain.filter(exchange.mutate().request(mutated).build());
                });
    }

    private boolean isWhitelisted(String path) {
        List<String> whitelist = authProperties.getWhitelist();
        if (whitelist == null) return false;
        return whitelist.stream().anyMatch(p -> pathMatcher.match(p, path));
    }

    /**
     * 查找当前路径+方法需要什么权限。无匹配返回 null（放行给下游）。
     */
    private String findRequiredPermission(String method, String path) {
        if (authProperties.getPathPermissions() == null) return null;
        for (AuthProperties.PathPermission pp : authProperties.getPathPermissions()) {
            boolean methodMatch = "*".equals(pp.getMethod()) || pp.getMethod().equalsIgnoreCase(method);
            if (methodMatch && pathMatcher.match(pp.getPattern(), path)) {
                return pp.getPermission();
            }
        }
        return null;
    }

    private Mono<Void> write403(ServerWebExchange exchange, String msg) {
        exchange.getResponse().setStatusCode(HttpStatus.FORBIDDEN);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        byte[] bytes = ("{\"code\":0,\"msg\":\"" + msg + "\"}").getBytes(StandardCharsets.UTF_8);
        DataBuffer buffer = exchange.getResponse().bufferFactory().wrap(bytes);
        return exchange.getResponse().writeWith(Mono.just(buffer));
    }

    private Mono<Void> write401(ServerWebExchange exchange, String msg) {
        exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        byte[] bytes = ("{\"code\":0,\"msg\":\"" + msg + "\"}").getBytes(StandardCharsets.UTF_8);
        DataBuffer buffer = exchange.getResponse().bufferFactory().wrap(bytes);
        return exchange.getResponse().writeWith(Mono.just(buffer));
    }

    @Override
    public int getOrder() {
        return -100;
    }
}
