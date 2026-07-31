package com.example.oa.business.context;

import java.util.List;

/**
 * 请求上下文 — 从 Gateway 转发的 Header 中提取，ThreadLocal 隔离。
 */
public final class UserContext {

    private static final ThreadLocal<String> USER_ID = new ThreadLocal<>();
    private static final ThreadLocal<String> EMPLOYEE_ID = new ThreadLocal<>();
    @SuppressWarnings("unchecked")
    private static final ThreadLocal<List<String>> PERMISSIONS = new ThreadLocal<>();
    private static final ThreadLocal<Integer> SCOPE = new ThreadLocal<>();

    private UserContext() {}

    public static void set(String userId, String employeeId, List<String> permissions) {
        USER_ID.set(userId);
        EMPLOYEE_ID.set(employeeId);
        PERMISSIONS.set(permissions);
    }

    public static void set(String userId, String employeeId, List<String> permissions, int scope) {
        USER_ID.set(userId);
        EMPLOYEE_ID.set(employeeId);
        PERMISSIONS.set(permissions);
        SCOPE.set(scope);
    }

    public static void clear() {
        USER_ID.remove();
        EMPLOYEE_ID.remove();
        PERMISSIONS.remove();
        SCOPE.remove();
    }

    public static String getUserId() { return USER_ID.get(); }
    public static String getEmployeeId() { return EMPLOYEE_ID.get(); }
    public static List<String> getPermissions() { return PERMISSIONS.get(); }

    public static int getScope() {
        Integer s = SCOPE.get();
        return s != null ? s : 1;
    }

    public static void setScope(int scope) {
        SCOPE.set(scope);
    }
}
