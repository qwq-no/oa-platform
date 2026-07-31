package com.example.oa.system.aspect;

import com.example.oa.common.annotation.RequirePermission;
import com.example.oa.common.exception.PermissionDeniedException;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * 权限校验 AOP — 拦截 @RequirePermission 注解的方法。
 * <p>
 * 权限字符串由 JwtAuthFilter 在请求入口从 JWT Roles 查 DB 后存入 SecurityContext，
 * 这里只做简单的 contains 判断。
 */
@Aspect
@Component
public class PermissionAspect {

    @Around("@annotation(requirePermission)")
    public Object checkPermission(ProceedingJoinPoint joinPoint, RequirePermission requirePermission) throws Throwable {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || auth.getAuthorities().isEmpty()) {
            throw new PermissionDeniedException("未登录或权限不足");
        }

        String required = requirePermission.value();
        boolean hasPermission = auth.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals(required));

        if (!hasPermission) {
            throw new PermissionDeniedException("缺少权限: " + required);
        }

        return joinPoint.proceed();
    }
}
