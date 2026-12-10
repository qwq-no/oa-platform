package com.example.oa.business.agent;

import com.example.oa.common.exception.BusinessException;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * B72：动作白名单与参数校验——**唯一入口**。
 * <p>
 * 白名单只有四个动作；参数先在这里做类型 + 范围校验，任何一项不过就 {@link BusinessException}，
 * 直接导致 dry-run 失败、不生成动作（plans/71 §六）。
 * 校验通过返回**归一化后的参数副本**：调用方只应该用这份，不再碰原始 map。
 */
public final class ActionRegistry {

    public static final String LEAVE_APPLY = "leave.apply";
    public static final String LEAVE_CANCEL = "leave.cancel";
    public static final String APPROVAL_BATCH = "approval.batch";
    public static final String NOTICE_PUBLISH = "notice.publish";

    public static final Set<String> ALL = Set.of(LEAVE_APPLY, LEAVE_CANCEL, APPROVAL_BATCH, NOTICE_PUBLISH);
    public static final Set<String> LEAVE_TYPES = Set.of("annual", "sick", "personal", "marriage");

    public static final int MAX_STEPS = 20;
    public static final int MAX_TITLE = 200;
    public static final int MAX_CONTENT = 1000;
    public static final int MAX_REASON = 500;
    public static final int MAX_USERS = 50;

    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("uuuu-MM-dd").withResolverStyle(ResolverStyle.STRICT);

    private ActionRegistry() {
    }

    public static boolean isSupported(String actionType) {
        return actionType != null && ALL.contains(actionType);
    }

    /** 不支持的动作一律 code=0「不支持的动作」，不给兜底。 */
    public static String requireSupported(String actionType) {
        if (!isSupported(actionType)) {
            throw new BusinessException("不支持的动作：" + (actionType == null ? "（空）" : actionType));
        }
        return actionType;
    }

    /** 校验并归一化参数；任何一项不过抛 {@link BusinessException}。 */
    public static Map<String, Object> validate(String actionType, Map<String, Object> raw) {
        requireSupported(actionType);
        Map<String, Object> params = raw == null ? Map.of() : raw;
        return switch (actionType) {
            case LEAVE_APPLY -> validateLeaveApply(params);
            case LEAVE_CANCEL -> validateLeaveCancel(params);
            case APPROVAL_BATCH -> validateApprovalBatch(params);
            case NOTICE_PUBLISH -> validateNoticePublish(params);
            default -> throw new BusinessException("不支持的动作：" + actionType);
        };
    }

    // ---------------------------------------------------------------- 各动作

    private static Map<String, Object> validateLeaveApply(Map<String, Object> params) {
        String leaveType = text(params, "leaveType");
        if (leaveType == null || !LEAVE_TYPES.contains(leaveType)) {
            throw new BusinessException("请假类型必须是 annual / sick / personal / marriage 之一");
        }
        LocalDate start = date(params, "startDate", "开始日期");
        LocalDate end = date(params, "endDate", "结束日期");
        if (end.isBefore(start)) {
            throw new BusinessException("结束日期不能早于开始日期");
        }
        long days = ChronoUnit.DAYS.between(start, end) + 1;
        if (days < 1 || days > 365) {
            throw new BusinessException("请假天数必须在 1–365 天之间（当前 " + days + " 天）");
        }
        String reason = text(params, "reason");
        if (reason != null && reason.length() > MAX_REASON) {
            throw new BusinessException("请假理由不能超过 " + MAX_REASON + " 字");
        }
        Map<String, Object> normalized = new LinkedHashMap<>();
        normalized.put("leaveType", leaveType);
        normalized.put("startDate", start.toString());
        normalized.put("endDate", end.toString());
        normalized.put("reason", reason == null ? "" : reason);
        normalized.put("days", (int) days);
        return normalized;
    }

    private static Map<String, Object> validateLeaveCancel(Map<String, Object> params) {
        String leaveId = text(params, "leaveId");
        if (leaveId == null) {
            throw new BusinessException("撤回请假必须给 leaveId");
        }
        String reason = text(params, "reason");
        if (reason != null && reason.length() > MAX_REASON) {
            throw new BusinessException("撤回原因不能超过 " + MAX_REASON + " 字");
        }
        Map<String, Object> normalized = new LinkedHashMap<>();
        normalized.put("leaveId", leaveId);
        normalized.put("reason", reason == null ? "" : reason);
        return normalized;
    }

    private static Map<String, Object> validateApprovalBatch(Map<String, Object> params) {
        Object rawItems = params.get("items");
        if (!(rawItems instanceof List<?> list) || list.isEmpty()) {
            throw new BusinessException("批量审批必须给 items（至少 1 条）");
        }
        if (list.size() > MAX_STEPS) {
            throw new BusinessException("批量审批一次最多 " + MAX_STEPS + " 条");
        }
        List<Map<String, Object>> items = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            if (!(list.get(i) instanceof Map<?, ?> item)) {
                throw new BusinessException("第 " + (i + 1) + " 条 items 不是对象");
            }
            String leaveId = text(cast(item), "leaveId");
            if (leaveId == null) {
                throw new BusinessException("第 " + (i + 1) + " 条 items 缺 leaveId");
            }
            String decision = text(cast(item), "decision");
            if (!"approve".equals(decision) && !"reject".equals(decision)) {
                throw new BusinessException("第 " + (i + 1) + " 条 decision 必须是 approve / reject");
            }
            String comment = text(cast(item), "comment");
            if (comment != null && comment.length() > MAX_REASON) {
                throw new BusinessException("第 " + (i + 1) + " 条审批意见不能超过 " + MAX_REASON + " 字");
            }
            Map<String, Object> normalized = new LinkedHashMap<>();
            normalized.put("leaveId", leaveId);
            normalized.put("decision", decision);
            normalized.put("comment", comment == null ? "" : comment);
            items.add(normalized);
        }
        Map<String, Object> normalized = new LinkedHashMap<>();
        normalized.put("items", items);
        return normalized;
    }

    private static Map<String, Object> validateNoticePublish(Map<String, Object> params) {
        String title = text(params, "title");
        if (title == null) {
            throw new BusinessException("通知标题不能为空");
        }
        if (title.length() > MAX_TITLE) {
            throw new BusinessException("通知标题不能超过 " + MAX_TITLE + " 字");
        }
        String content = text(params, "content");
        if (content == null) {
            throw new BusinessException("通知正文不能为空");
        }
        if (content.length() > MAX_CONTENT) {
            throw new BusinessException("通知正文不能超过 " + MAX_CONTENT + " 字");
        }
        String targetType = text(params, "targetType");
        if (targetType == null) {
            targetType = "specific";
        }
        if (!"specific".equals(targetType) && !"all".equals(targetType)) {
            throw new BusinessException("targetType 必须是 specific / all");
        }
        List<String> userIds = new ArrayList<>();
        if ("specific".equals(targetType)) {
            Object rawUsers = params.get("userIds");
            if (!(rawUsers instanceof List<?> list) || list.isEmpty()) {
                throw new BusinessException("定向通知必须指定 userIds（至少 1 人）");
            }
            if (list.size() > MAX_USERS) {
                throw new BusinessException("定向通知一次最多 " + MAX_USERS + " 人");
            }
            Set<String> dedup = new LinkedHashSet<>();
            for (Object value : list) {
                String uid = value == null ? null : value.toString().trim();
                if (uid == null || uid.isEmpty()) {
                    throw new BusinessException("userIds 里有空值");
                }
                dedup.add(uid);
            }
            userIds.addAll(dedup);
        }
        Map<String, Object> normalized = new LinkedHashMap<>();
        normalized.put("title", title);
        normalized.put("content", content);
        normalized.put("targetType", targetType);
        normalized.put("userIds", userIds);
        return normalized;
    }

    // ---------------------------------------------------------------- 小工具

    /** 只用于纯函数校验（与 LeaveServiceImpl.parseDate 同一口径：严格 yyyy-MM-dd）。 */
    public static LocalDate parseDate(String field, String value) {
        try {
            return LocalDate.parse(value, DATE);
        } catch (DateTimeParseException e) {
            throw new BusinessException(field + "格式必须为 yyyy-MM-dd（当前 " + value + "）");
        }
    }

    public static long daysBetween(String startDate, String endDate) {
        return ChronoUnit.DAYS.between(parseDate("开始日期", startDate), parseDate("结束日期", endDate)) + 1;
    }

    private static LocalDate date(Map<String, Object> params, String field, String label) {
        String value = text(params, field);
        if (value == null) {
            throw new BusinessException(label + "不能为空");
        }
        return parseDate(label, value);
    }

    private static String text(Map<String, Object> params, String field) {
        Object value = params.get(field);
        if (value == null) {
            return null;
        }
        String text = value.toString().trim();
        return text.isEmpty() ? null : text;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> cast(Map<?, ?> item) {
        return (Map<String, Object>) item;
    }
}
