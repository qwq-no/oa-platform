package com.example.oa.gateway.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Gateway 鉴权配置 — 白名单 + path→permission。
 * <p>
 * 角色→权限映射已改为动态解析（RolePermissionService: Redis 缓存 + system-service DB），
 * 不再由此处硬编码。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.auth")
public class AuthProperties {

    /** 跳过 JWT 鉴权的路径（Ant 风格） */
    private List<String> whitelist;

    /** 路径→权限映射：method + Ant 路径 → 所需权限标识 */
    private List<PathPermission> pathPermissions;

    @Data
    public static class PathPermission {
        private String method;    // GET / POST / PUT / DELETE
        private String pattern;   // Ant 风格：/api/employees, /api/employees/**
        private String permission;
    }
}
