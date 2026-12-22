package com.example.oa.business.aspect;

import com.example.oa.business.context.UserContext;
import com.example.oa.business.controller.AssistantController;
import com.example.oa.business.pojo.dto.AssistantRouteRequest;
import com.example.oa.common.annotation.RequirePermission;
import com.example.oa.common.exception.PermissionDeniedException;
import jakarta.servlet.http.HttpServletRequest;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.Signature;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** B121：助手入口的第二道权限校验与其它模块一样只认真实 kb:ask。 */
class AssistantPermissionAspectTest {

    private final AssistantPermissionAspect aspect = new AssistantPermissionAspect();

    @AfterEach
    void clear() {
        UserContext.clear();
    }

    @Test
    void dataQuery_withoutKbAsk_isDeniedBeforeControllerRuns() throws Throwable {
        UserContext.set("u32", "EMP0032", List.of(), 1);
        ProceedingJoinPoint joinPoint = mock(ProceedingJoinPoint.class);
        Signature signature = mock(Signature.class);
        when(joinPoint.getSignature()).thenReturn(signature);
        when(signature.toShortString()).thenReturn("AssistantController.dataQuery(..)");

        assertThrows(PermissionDeniedException.class, () -> aspect.check(joinPoint, requirePermission()));
        verify(joinPoint, never()).proceed();
    }

    @Test
    void dataQuery_withKbAsk_proceeds() throws Throwable {
        UserContext.set("u5", "EMP0005", List.of("kb:ask"), 3);
        ProceedingJoinPoint joinPoint = mock(ProceedingJoinPoint.class);
        when(joinPoint.proceed()).thenReturn("ok");

        assertEquals("ok", aspect.check(joinPoint, requirePermission()));
        verify(joinPoint).proceed();
    }

    private static RequirePermission requirePermission() throws NoSuchMethodException {
        return AssistantController.class
                .getMethod("dataQuery", HttpServletRequest.class, AssistantRouteRequest.class)
                .getAnnotation(RequirePermission.class);
    }
}
