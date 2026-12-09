package com.example.oa.business.support;

import com.example.oa.common.exception.BusinessException;

import java.util.Map;
import java.util.Set;

/**
 * 补卡状态机（B62）。**唯一出口**：任何改 {@code attendance_makeup.status} 的地方都必须先过这里。
 *
 * <pre>
 * pending → approved / rejected / cancelled
 * approved / rejected / cancelled → 终态
 * </pre>
 */
public final class AttendanceMakeupStateMachine {

    public static final String PENDING = "pending";
    public static final String APPROVED = "approved";
    public static final String REJECTED = "rejected";
    public static final String CANCELLED = "cancelled";

    private static final Map<String, Set<String>> ALLOWED = Map.of(
            PENDING, Set.of(APPROVED, REJECTED, CANCELLED));

    private AttendanceMakeupStateMachine() {
    }

    public static boolean canTransit(String from, String to) {
        if (from == null || to == null) {
            return false;
        }
        return ALLOWED.getOrDefault(from, Set.of()).contains(to);
    }

    public static void assertCanTransit(String from, String to) {
        if (!canTransit(from, to)) {
            throw new BusinessException("非法状态迁移：" + from + " → " + to);
        }
    }

    public static boolean isTerminal(String status) {
        return APPROVED.equals(status) || REJECTED.equals(status) || CANCELLED.equals(status);
    }
}
