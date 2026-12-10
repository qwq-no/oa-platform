package com.example.oa.business.agent;

import com.example.oa.business.mapper.LeaveRequestMapper;
import com.example.oa.business.pojo.dto.LeaveApplyDTO;
import com.example.oa.business.pojo.dto.LeaveApproveDTO;
import com.example.oa.business.pojo.dto.NotificationPublishDTO;
import com.example.oa.business.pojo.entity.AiAction;
import com.example.oa.business.pojo.entity.LeaveRequest;
import com.example.oa.business.service.LeaveService;
import com.example.oa.business.service.NotificationService;
import com.example.oa.business.semantic.support.Json;
import com.example.oa.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * B72：执行**一步**动作——只调现有 Service 方法，不在这里重写业务逻辑（plans/71 §五）。
 * <p>
 * 返回的 {@link Outcome} 会被写进账本的 {@code before_json / after_json / compensation_json}，
 * 所以这里不吞异常：失败让上层标 {@code failed} 并停在该步。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ActExecutor {

    /** {@code before} 可为 null（提交请假没有「之前的状态」）。 */
    public record Outcome(Map<String, Object> before,
                          Map<String, Object> after,
                          Map<String, Object> compensation,
                          String summary) {
    }

    private final LeaveService leaveService;
    private final NotificationService notificationService;
    private final LeaveRequestMapper leaveRequestMapper;

    public Outcome execute(AiAction action, String employeeId, String operatorRole) {
        Map<String, Object> params = params(action);
        return switch (action.getActionType()) {
            case ActionRegistry.LEAVE_APPLY -> apply(employeeId, params);
            case ActionRegistry.LEAVE_CANCEL -> cancel(employeeId, operatorRole, params);
            case ActionRegistry.APPROVAL_BATCH -> approveBatch(employeeId, operatorRole, params);
            case ActionRegistry.NOTICE_PUBLISH -> publish(employeeId, params);
            default -> throw new BusinessException("不支持的动作：" + action.getActionType());
        };
    }

    // ---------------------------------------------------------------- 各动作

    private Outcome apply(String employeeId, Map<String, Object> params) {
        LeaveApplyDTO dto = new LeaveApplyDTO();
        dto.setLeaveType(text(params, "leaveType"));
        dto.setStartDate(text(params, "startDate"));
        dto.setEndDate(text(params, "endDate"));
        dto.setReason(text(params, "reason"));

        String leaveId = leaveService.apply(employeeId, dto);

        Map<String, Object> after = new LinkedHashMap<>();
        after.put("leaveId", leaveId);
        after.put("status", "pending");
        after.put("leaveType", dto.getLeaveType());
        after.put("startDate", dto.getStartDate());
        after.put("endDate", dto.getEndDate());
        Map<String, Object> compensation = new LinkedHashMap<>();
        compensation.put("action", ActionRegistry.LEAVE_CANCEL);
        compensation.put("leaveId", leaveId);
        log.info("Agent 执行 leave.apply: employeeId={}, leaveId={}", employeeId, leaveId);
        return new Outcome(null, after, compensation, "已提交请假单 " + leaveId + "（pending）");
    }

    private Outcome cancel(String employeeId, String operatorRole, Map<String, Object> params) {
        String leaveId = text(params, "leaveId");
        LeaveRequest before = leaveRequestMapper.selectById(leaveId);
        Map<String, Object> beforeJson = snapshot(before);

        leaveService.cancel(leaveId, employeeId, operatorRole, text(params, "reason"));

        Map<String, Object> after = new LinkedHashMap<>();
        after.put("leaveId", leaveId);
        after.put("status", "cancelled");
        log.info("Agent 执行 leave.cancel: employeeId={}, leaveId={}", employeeId, leaveId);
        return new Outcome(beforeJson, after, null, "已撤回请假单 " + leaveId + "（cancelled）");
    }

    /**
     * 批量审批：一个动作里逐单调 {@code approve}，**一单失败不影响其它单**（错误逐条列出）；
     * 全部失败才整体判 failed。
     */
    private Outcome approveBatch(String employeeId, String operatorRole, Map<String, Object> params) {
        Object raw = params.get("items");
        if (!(raw instanceof List<?> items) || items.isEmpty()) {
            throw new BusinessException("批量审批缺少 items");
        }
        List<Map<String, Object>> beforeItems = new ArrayList<>();
        List<Map<String, Object>> results = new ArrayList<>();
        int succeeded = 0;
        int failed = 0;
        for (Object value : items) {
            if (!(value instanceof Map<?, ?> item)) {
                continue;
            }
            String leaveId = item.get("leaveId") == null ? null : item.get("leaveId").toString();
            String decision = item.get("decision") == null ? null : item.get("decision").toString();
            String comment = item.get("comment") == null ? "" : item.get("comment").toString();

            LeaveRequest before = leaveRequestMapper.selectById(leaveId);
            Map<String, Object> beforeItem = snapshot(before);
            beforeItem.put("decision", decision);
            beforeItems.add(beforeItem);

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("leaveId", leaveId);
            result.put("decision", decision);
            try {
                LeaveApproveDTO dto = new LeaveApproveDTO();
                dto.setApproved("approve".equals(decision));
                dto.setComment(comment);
                leaveService.approve(leaveId, employeeId, operatorRole, dto);
                result.put("status", "ok");
                succeeded++;
            } catch (Exception e) {
                result.put("status", "failed");
                result.put("error", shortMessage(e));
                failed++;
            }
            results.add(result);
        }
        if (succeeded == 0) {
            String errors = results.stream()
                    .map(r -> r.get("leaveId") + "：" + r.get("error"))
                    .reduce((a, b) -> a + "；" + b).orElse("无有效条目");
            throw new BusinessException("批量审批全部失败：" + errors);
        }
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("items", results);
        after.put("succeeded", succeeded);
        after.put("failed", failed);
        Map<String, Object> beforeJson = new LinkedHashMap<>();
        beforeJson.put("items", beforeItems);
        log.info("Agent 执行 approval.batch: employeeId={}, 成功={}, 失败={}", employeeId, succeeded, failed);
        return new Outcome(beforeJson, after, null,
                "批量审批：成功 " + succeeded + " 条，失败 " + failed + " 条");
    }

    private Outcome publish(String employeeId, Map<String, Object> params) {
        String targetType = text(params, "targetType");
        NotificationPublishDTO dto = new NotificationPublishDTO();
        dto.setTitle(text(params, "title"));
        dto.setContent(text(params, "content"));
        dto.setTargetType(targetType);
        dto.setType("all".equals(targetType) ? "announcement" : "notice");
        if ("specific".equals(targetType)) {
            List<String> userIds = new ArrayList<>();
            Object raw = params.get("userIds");
            if (raw instanceof List<?> list) {
                for (Object v : list) {
                    if (v != null) {
                        userIds.add(v.toString());
                    }
                }
            }
            dto.setTargetUserIds(userIds);
            dto.setTargetInfo("Agent 指定 " + userIds.size() + " 人");
        } else {
            dto.setTargetInfo("全员公告");
        }

        String notificationId = notificationService.publish(employeeId, dto);

        Map<String, Object> after = new LinkedHashMap<>();
        after.put("notificationId", notificationId);
        after.put("targetType", targetType);
        after.put("recipients", "all".equals(targetType) ? "all" : dto.getTargetUserIds().size());
        Map<String, Object> compensation = new LinkedHashMap<>();
        compensation.put("action", "deleteNotification");
        compensation.put("notificationId", notificationId);
        log.info("Agent 执行 notice.publish: employeeId={}, notificationId={}, targetType={}",
                employeeId, notificationId, targetType);
        return new Outcome(null, after, compensation,
                "已发布" + ("all".equals(targetType) ? "全员公告" : "定向通知 " + dto.getTargetUserIds().size() + " 人"));
    }

    // ---------------------------------------------------------------- 工具

    private Map<String, Object> snapshot(LeaveRequest leave) {
        Map<String, Object> map = new LinkedHashMap<>();
        if (leave == null) {
            return map;
        }
        map.put("leaveId", leave.getId());
        map.put("employeeId", leave.getEmployeeId());
        map.put("leaveType", leave.getLeaveType());
        map.put("startDate", leave.getStartDate());
        map.put("endDate", leave.getEndDate());
        map.put("durationDays", leave.getDurationDays());
        map.put("status", leave.getStatus());
        map.put("approverId", leave.getApproverId());
        map.put("currentLevel", leave.getCurrentLevel());
        map.put("totalLevels", leave.getTotalLevels());
        return map;
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> params(AiAction action) {
        Map<String, Object> map = Json.read(action.getParamsJson(), Map.class);
        return map == null ? Map.of() : map;
    }

    private static String text(Map<String, Object> params, String field) {
        Object value = params.get(field);
        return value == null ? null : value.toString();
    }

    private static String shortMessage(Exception e) {
        String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        return msg.length() > 200 ? msg.substring(0, 200) : msg;
    }
}
