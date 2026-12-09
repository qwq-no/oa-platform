package com.example.oa.business.filter;

import com.example.oa.business.context.UserContext;
import com.example.oa.common.utils.JwtUtil;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 请求上下文过滤器。
 * <p>
 * Gateway 已验证 JWT + 权限并在 Header 设 X-Authenticated=true，
 * 本过滤器信任此标记。
 */
@Slf4j
public class UserContextFilter extends OncePerRequestFilter {

    private final JwtUtil jwtUtil;
    private final AntPathMatcher pathMatcher = new AntPathMatcher();

    private static final List<String> WHITE_LIST = List.of("/error", "/document/health");

    public UserContextFilter(JwtUtil jwtUtil) {
        this.jwtUtil = jwtUtil;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) return true;
        return WHITE_LIST.stream().anyMatch(p -> pathMatcher.match(p, path));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String path = request.getRequestURI();
        String method = request.getMethod();

        log.debug("=== UserContextFilter: {} {} ===", method, path);
        log.debug("  X-Authenticated = {}", request.getHeader("X-Authenticated"));
        log.debug("  X-User-Id       = {}", request.getHeader("X-User-Id"));
        log.debug("  X-User-Permissions = {}", request.getHeader("X-User-Permissions"));

        try {
            // Gateway 模式：信任 X-Authenticated 标记
            if ("true".equals(request.getHeader("X-Authenticated"))) {
                String userId = request.getHeader("X-User-Id");
                String employeeId = request.getHeader("X-Employee-Id");
                String permHeader = request.getHeader("X-User-Permissions");

                request.setAttribute("userId", userId);
                request.setAttribute("employeeId", employeeId);

                List<String> permissions = (permHeader != null && !permHeader.isBlank())
                        ? Arrays.asList(permHeader.split(","))
                        : Collections.emptyList();

                String scopeHeader = request.getHeader("X-User-Scope");
                int scope = parseScope(scopeHeader);
                request.setAttribute("scope", scope);

                UserContext.set(userId, employeeId, permissions, scope);

                List<SimpleGrantedAuthority> authorities = permissions.stream()
                        .map(SimpleGrantedAuthority::new)
                        .collect(Collectors.toList());
                UsernamePasswordAuthenticationToken authentication =
                        new UsernamePasswordAuthenticationToken(userId, null, authorities);
                SecurityContextHolder.getContext().setAuthentication(authentication);

                log.debug("  → Gateway 模式，Authentication 已设置");
                filterChain.doFilter(request, response);
                return;
            }

            // 独立模式：解析 JWT
            String auth = request.getHeader(HttpHeaders.AUTHORIZATION);
            if (auth == null || !auth.startsWith("Bearer ")) {
                write401(response, "Missing Authorization header");
                return;
            }
            String token = auth.substring(7).trim();
            Claims claims = jwtUtil.parseToken(token);
            String userId = claims.get("UserId", String.class);
            if (userId == null || userId.isBlank()) {
                write401(response, "UserId missing");
                return;
            }
            String employeeId = claims.get("EmployeeId", String.class);
            @SuppressWarnings("unchecked")
            List<String> roles = claims.get("Roles", List.class);
            List<String> permissions = resolvePermissions(roles);
            int scope = resolveScope(roles);

            request.setAttribute("userId", userId);
            request.setAttribute("employeeId", employeeId);
            request.setAttribute("scope", scope);

            UserContext.set(userId, employeeId, permissions, scope);

            List<SimpleGrantedAuthority> authorities = permissions.stream()
                    .map(SimpleGrantedAuthority::new)
                    .collect(Collectors.toList());
            UsernamePasswordAuthenticationToken authentication =
                    new UsernamePasswordAuthenticationToken(userId, null, authorities);
            SecurityContextHolder.getContext().setAuthentication(authentication);

            log.debug("  → JWT 独立模式，Authentication 已设置");
            filterChain.doFilter(request, response);
        } catch (ExpiredJwtException e) {
            write401(response, "Token expired");
        } catch (JwtException | IllegalArgumentException e) {
            write401(response, "Token invalid");
        } finally {
            UserContext.clear();
        }
    }

    private List<String> resolvePermissions(List<String> roles) {
        if (roles == null || roles.isEmpty()) return Collections.emptyList();
        Map<String, List<String>> map = getRolePermissionMap();
        Set<String> perms = new LinkedHashSet<>();
        for (String role : roles) {
            List<String> p = map.get(role);
            if (p != null) perms.addAll(p);
        }
        return new ArrayList<>(perms);
    }

    /**
     * 独立模式（直连 8082、不经网关）下的角色→权限表。
     * <p>
     * 只对「角色名」生效，与库里 sys_menu 的权限行是两套来源：网关模式用
     * {@code X-User-Permissions}（来自 sys_menu），直连模式用这张表。新增权限码时
     * 两处都要加，否则直连会 403 而经网关却是通的——很难查。
     */
    private Map<String, List<String>> getRolePermissionMap() {
        Map<String, List<String>> map = new LinkedHashMap<>();
        map.put("admin", List.of("employee:list",
                "department:list",
                "role:list",
                "menu:list",
                "attendance:checkin", "attendance:list", "attendance:config",
                "attendance:makeup", "attendance:makeup:approve",
                "leave:apply", "leave:list", "leave:approve", "leave:status",
                "notification:list", "notification:publish", "dashboard:view",
                "document:use", "document:extract", "seal:apply", "seal:manage", "seal:use", "sign:use",
                "document:archive", "document:archive:manage",
                "kb:ask", "kb:manage"));
        map.put("general_manager", List.of("employee:list",
                "department:list",
                "role:list",
                "menu:list",
                "attendance:checkin", "attendance:list", "attendance:config",
                "attendance:makeup", "attendance:makeup:approve",
                "leave:apply", "leave:list", "leave:approve", "leave:status",
                "notification:list", "notification:publish", "dashboard:view",
                "document:use", "document:extract", "seal:apply", "seal:manage", "seal:use", "sign:use",
                "document:archive", "document:archive:manage",
                "kb:ask", "kb:manage"));
        map.put("hr", List.of("employee:list",
                "department:list",
                "attendance:checkin", "attendance:list", "attendance:config",
                "attendance:makeup",
                "leave:apply", "leave:list", "leave:status",
                "notification:list", "notification:publish", "dashboard:view",
                "role:list",
                "document:use", "document:extract", "seal:apply", "seal:manage", "seal:use",
                "kb:ask"));
        map.put("manager", List.of(
                "attendance:checkin", "attendance:list",
                "attendance:makeup", "attendance:makeup:approve",
                "leave:apply", "leave:list", "leave:approve", "leave:status",
                "notification:list", "notification:publish", "dashboard:view",
                "department:list",
                "document:use", "document:extract", "seal:apply",
                "document:archive", "document:archive:manage",
                "kb:ask"));
        map.put("employee", List.of(
                "attendance:checkin", "attendance:list",
                "attendance:makeup",
                "leave:apply", "leave:list",
                "notification:list",
                "document:use", "document:extract", "seal:apply",
                "kb:ask"));
        return map;
    }

    private int resolveScope(List<String> roles) {
        if (roles == null || roles.isEmpty()) return 1;
        int maxScope = 1;
        for (String r : roles) {
            switch (r) {
                case "admin":
                case "general_manager":
                case "hr":
                    maxScope = Math.max(maxScope, 3);
                    break;
                case "manager":
                    maxScope = Math.max(maxScope, 2);
                    break;
            }
        }
        return maxScope;
    }

    private int parseScope(String header) {
        if (header == null || header.isBlank()) return 1;
        try {
            return Integer.parseInt(header);
        } catch (NumberFormatException e) {
            return 1;
        }
    }

    private void write401(HttpServletResponse response, String msg) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write("{\"code\":0,\"msg\":\"" + msg + "\"}");
    }
}
