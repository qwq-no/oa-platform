package com.example.oa.business.kb.aspect;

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
 * 知识库模块的权限校验（第二道，防绕过网关直连 8082）。
 * <p>
 * 为什么单独一个切面：既有的 {@code DocumentPermissionAspect} 切点写死
 * {@code document.controller..*}，kb 包的 Controller 不在其内；把它的切点放宽会
 * 顺带改变其它模块的行为，所以按模块各留一个切面，切点各自收敛。
 */
@Slf4j
@Aspect
@Component
public class KbPermissionAspect {

    @Around("execution(* com.example.oa.business.kb.controller..*(..)) && @annotation(requirePermission)")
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
