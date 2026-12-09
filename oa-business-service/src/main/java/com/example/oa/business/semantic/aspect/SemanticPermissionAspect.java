package com.example.oa.business.semantic.aspect;

import com.example.oa.business.context.UserContext;
import com.example.oa.common.annotation.RequirePermission;
import com.example.oa.common.exception.PermissionDeniedException;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 语义层权限（第二道，防绕过网关直连 8082）。
 * <p>
 * 与 {@code KbPermissionAspect} 同样的做法：切点收敛在
 * {@code semantic.controller..*}，不放宽既有切面。
 */
@Slf4j
@Aspect
@Component
public class SemanticPermissionAspect {

    @Around("execution(* com.example.oa.business.semantic.controller..*(..)) && @annotation(requirePermission)")
    public Object check(ProceedingJoinPoint joinPoint, RequirePermission requirePermission) throws Throwable {
        String required = requirePermission.value();
        List<String> permissions = UserContext.getPermissions();
        if (permissions == null || !permissions.contains(required)) {
            log.warn("拒绝访问：{} 需要 {}，实际 {}", joinPoint.getSignature().toShortString(), required, permissions);
            throw new PermissionDeniedException();
        }
        return joinPoint.proceed();
    }
}
