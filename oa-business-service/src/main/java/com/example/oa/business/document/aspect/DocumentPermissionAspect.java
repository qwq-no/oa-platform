package com.example.oa.business.document.aspect;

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
 * 文档模块的权限校验。
 * <p>
 * 网关已经按路径挡了一层，这里是**第二道**：防止绕过网关直连服务端口（8082）调用。
 * 只作用于 document 包的 Controller，避免影响既有模块的行为。
 */
@Slf4j
@Aspect
@Component
public class DocumentPermissionAspect {

    @Around("execution(* com.example.oa.business.document.controller..*(..)) && @annotation(requirePermission)")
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
