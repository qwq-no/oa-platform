package com.example.oa.system.filter;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.example.oa.common.utils.JwtUtil;
import com.example.oa.system.mapper.MenuMapper;
import com.example.oa.system.mapper.RoleMapper;
import com.example.oa.system.mapper.SysRoleMenuMapper;
import com.example.oa.system.mapper.SysUserRoleMapper;
import com.example.oa.system.pojo.entity.*;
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
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * JWT 鉴权过滤器。
 * <p>
 * Gateway 已验证 JWT + 权限并在 Header 设 X-Authenticated=true，
 * 本过滤器只认这个标记：有 → 设 SecurityContext；无 → 拦截。
 */
@Slf4j
public class JwtAuthFilter extends OncePerRequestFilter {

    private final JwtUtil jwtUtil;
    private final AntPathMatcher pathMatcher = new AntPathMatcher();

    private final SysUserRoleMapper userRoleMapper;
    private final RoleMapper roleMapper;
    private final SysRoleMenuMapper roleMenuMapper;
    private final MenuMapper menuMapper;

    private static final List<String> WHITE_LIST = List.of(
            "/auth/login",
            "/auth/refresh",
            "/internal/**",
            "/error"
    );

    public JwtAuthFilter(JwtUtil jwtUtil, SysUserRoleMapper userRoleMapper,
                         RoleMapper roleMapper, SysRoleMenuMapper roleMenuMapper,
                         MenuMapper menuMapper) {
        this.jwtUtil = jwtUtil;
        this.userRoleMapper = userRoleMapper;
        this.roleMapper = roleMapper;
        this.roleMenuMapper = roleMenuMapper;
        this.menuMapper = menuMapper;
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

        log.debug("=== JwtAuthFilter: {} {} ===", method, path);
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

                Set<String> permissions = (permHeader != null && !permHeader.isBlank())
                        ? Arrays.stream(permHeader.split(","))
                                .collect(Collectors.toCollection(LinkedHashSet::new))
                        : new LinkedHashSet<>();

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
                write401(response, "Missing or invalid Authorization header");
                return;
            }

            String token = auth.substring(7).trim();
            if (token.isEmpty()) {
                write401(response, "Empty token");
                return;
            }

            Claims claims = jwtUtil.parseToken(token);
            String userId = claims.get("UserId", String.class);
            if (userId == null || userId.isBlank()) {
                write401(response, "UserId missing in token");
                return;
            }
            request.setAttribute("userId", userId);

            @SuppressWarnings("unchecked")
            List<String> roles = claims.get("Roles", List.class);
            Set<String> permissions = resolvePermissions(roles);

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
        }
    }

    private Set<String> resolvePermissions(List<String> roles) {
        Set<String> permissions = new LinkedHashSet<>();
        if (roles == null || roles.isEmpty()) return permissions;

        List<SysRole> roleList = roleMapper.selectList(
                new QueryWrapper<SysRole>().in("code", roles).eq("status", 1));
        for (SysRole role : roleList) {
            List<SysRoleMenu> roleMenus = roleMenuMapper.selectList(
                    new QueryWrapper<SysRoleMenu>().eq("role_id", role.getId()));
            for (SysRoleMenu rm : roleMenus) {
                SysMenu menu = menuMapper.selectById(rm.getMenuId());
                if (menu != null && menu.getPermission() != null && !menu.getPermission().isEmpty()
                        && menu.getStatus() != null && menu.getStatus() == 1) {
                    permissions.add(menu.getPermission());
                }
            }
        }
        return permissions;
    }

    private void write401(HttpServletResponse response, String msg) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write("{\"code\":401,\"msg\":\"" + msg + "\"}");
    }
}
