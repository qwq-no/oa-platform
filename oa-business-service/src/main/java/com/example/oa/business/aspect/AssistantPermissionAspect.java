package com.example.oa.business.aspect;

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
 * B121：助手入口（route / data-query）的第二道权限校验。
 * <p>
 * 与 {@code KbPermissionAspect} 同样的做法、切点收敛在
 * {@code controller.AssistantController}，避免放宽既有切面。只复用 {@code kb:ask}。
 */
@Slf4j
@Aspect
@Component
public class AssistantPermissionAspect {

    @Around("execution(* com.example.oa.business.controller.AssistantController.*(..)) && @annotation(requirePermission)")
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
