package com.example.oa.business.support;

import com.example.oa.common.exception.BusinessException;

import java.util.Map;
import java.util.Set;

/**
 * 请假状态机（B61）。**唯一出口**：任何改 {@code leave_request.status} 的地方都必须先过这里。
 *
 * <pre>
 * pending  → approved / rejected / cancelled
 * approved → cancelled / closed
 * rejected / cancelled / closed → 终态
 * </pre>
 *
 * 取值沿用既有小写（迁移 31 只加取值，不改列定义）。
 */
public final class LeaveStateMachine {

    public static final String PENDING = "pending";
    public static final String APPROVED = "approved";
    public static final String REJECTED = "rejected";
    public static final String CANCELLED = "cancelled";
    public static final String CLOSED = "closed";

    private static final Map<String, Set<String>> ALLOWED = Map.of(
            PENDING, Set.of(APPROVED, REJECTED, CANCELLED),
            APPROVED, Set.of(CANCELLED, CLOSED));

    private LeaveStateMachine() {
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
        return REJECTED.equals(status) || CANCELLED.equals(status) || CLOSED.equals(status);
    }
}
