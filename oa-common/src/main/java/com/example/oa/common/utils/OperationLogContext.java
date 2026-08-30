package com.example.oa.common.utils;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * 操作日志上下文辅助 — 从当前请求线程提取操作人ID 与来源IP。
 * <p>
 * 两个服务（system / business）共用。当前用户ID：
 *  - Gateway 模式：filter 已放入 request attribute "userId"
 *  - 独立模式：security filter 同样放置
 * IP 解析：优先取代理头 X-Forwarded-For / X-Real-IP，回退 getRemoteAddr。
 */
public final class OperationLogContext {

    private OperationLogContext() {}

    /**
     * 取当前请求的用户ID。
     */
    public static String currentUserId() {
        HttpServletRequest req = currentRequest();
        if (req == null) return null;
        Object uid = req.getAttribute("userId");
        if (uid instanceof String s && !s.isBlank()) return s;
        // 回退 Header（部分场景只透传 Header）
        String h = req.getHeader("X-User-Id");
        return (h != null && !h.isBlank()) ? h : null;
    }

    /**
     * 取当前请求的来源IP。
     */
    public static String currentIp() {
        HttpServletRequest req = currentRequest();
        if (req == null) return null;
        return resolveIp(req);
    }

    /**
     * 取当前请求的 employeeId（用于解析操作人姓名）。
     */
    public static String currentEmployeeId() {
        HttpServletRequest req = currentRequest();
        if (req == null) return null;
        Object eid = req.getAttribute("employeeId");
        if (eid instanceof String s && !s.isBlank()) return s;
        String h = req.getHeader("X-Employee-Id");
        return (h != null && !h.isBlank()) ? h : null;
    }

    private static HttpServletRequest currentRequest() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            return attrs.getRequest();
        }
        return null;
    }

    private static String resolveIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            int idx = forwarded.indexOf(',');
            return (idx > 0 ? forwarded.substring(0, idx) : forwarded).trim();
        }
        String real = request.getHeader("X-Real-IP");
        if (real != null && !real.isBlank()) return real.trim();
        return request.getRemoteAddr();
    }
}
