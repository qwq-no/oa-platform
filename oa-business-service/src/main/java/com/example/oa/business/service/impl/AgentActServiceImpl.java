package com.example.oa.business.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.example.oa.business.agent.ActExecutor;
import com.example.oa.business.agent.ActionRegistry;
import com.example.oa.business.agent.ApprovalAdvisor;
import com.example.oa.business.feign.AiActClient;
import com.example.oa.business.mapper.AiActionMapper;
import com.example.oa.business.mapper.AiPlanMapper;
import com.example.oa.business.mapper.AiPlanRevisionMapper;
import com.example.oa.business.mapper.LeaveApprovalStepMapper;
import com.example.oa.business.mapper.LeaveRequestMapper;
import com.example.oa.business.mapper.NotificationMapper;
import com.example.oa.business.mapper.NotificationUserMapper;
import com.example.oa.business.pojo.dto.ActExecuteRequest;
import com.example.oa.business.pojo.dto.ActPlanRequest;
import com.example.oa.business.pojo.entity.AiAction;
import com.example.oa.business.pojo.entity.AiPlan;
import com.example.oa.business.pojo.entity.AiPlanRevision;
import com.example.oa.business.pojo.entity.LeaveApprovalStep;
import com.example.oa.business.pojo.entity.LeaveBalance;
import com.example.oa.business.pojo.entity.LeaveRequest;
import com.example.oa.business.pojo.entity.NotificationUser;
import com.example.oa.business.pojo.vo.ActExecuteResultVO;
import com.example.oa.business.pojo.vo.ActPlanVO;
import com.example.oa.business.pojo.vo.ActStepResultVO;
import com.example.oa.business.pojo.vo.ActStepVO;
import com.example.oa.business.service.AgentActService;
import com.example.oa.business.service.LeaveApprovalService;
import com.example.oa.business.service.LeaveBalanceService;
import com.example.oa.business.service.LeaveService;
import com.example.oa.business.service.NotificationService;
import com.example.oa.business.semantic.service.PeopleDirectory;
import com.example.oa.business.semantic.support.Json;
import com.example.oa.business.support.LeaveStateMachine;
import com.example.oa.common.dto.AiActParseResponse;
import com.example.oa.common.dto.AiActPatch;
import com.example.oa.common.dto.AiActReviseRequest;
import com.example.oa.common.dto.AiActReviseResponse;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.exception.PermissionDeniedException;
import com.example.oa.common.result.Result;
import com.example.oa.common.utils.TokenUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * B72：Agent 执行层实现。
 * <p>
 * 关键取舍（写进报告，不再重复解释）：
 * <ul>
 *   <li>方案生成是 <b>规则 + 模板</b>：审批类 0 次模型调用，只有「用户原话解析 / 对话式改方案」才各花一次小调用；</li>
 *   <li>原文（{@code reason}）原样进 {@code source_json}，不进模型上下文；</li>
 *   <li>执行只调现有 Service 方法；某步失败停在该步，已成功的保留（补偿模型）；</li>
 *   <li>授权令牌一次性、5 分钟；执行再校验 {@code plan.user_id == 当前登录人}。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgentActServiceImpl implements AgentActService {

    private static final DateTimeFormatter DB_DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter MM_DD = DateTimeFormatter.ofPattern("MM-dd");

    private static final int PLAN_TTL_MINUTES = 30;
    private static final int TOKEN_TTL_MINUTES = 5;
    private static final int MAX_GOAL = 500;
    private static final int MAX_RATIONALE = 1000;
    private static final String CONFIRM_WORD = "确认";

    private final AiPlanMapper planMapper;
    private final AiPlanRevisionMapper revisionMapper;
    private final AiActionMapper actionMapper;
    private final LeaveService leaveService;
    private final LeaveBalanceService balanceService;
    private final LeaveApprovalService approvalService;
    private final LeaveApprovalStepMapper stepMapper;
    private final LeaveRequestMapper leaveRequestMapper;
    private final NotificationService notificationService;
    private final NotificationMapper notificationMapper;
    private final NotificationUserMapper notificationUserMapper;
    private final PeopleDirectory directory;
    private final AiActClient aiActClient;
    private final ActExecutor executor;

    /** 生成方案时的一步草稿：落库前先把「给用户看的东西」都算好。 */
    private record Draft(String actionType,
                         Map<String, Object> params,
                         String summary,
                         String rationale,
                         Map<String, Object> source,
                         Map<String, Object> preview,
                         boolean needsHuman,
                         String error) {
    }

    // ================================================================ 生成方案

    @Override
    public ActPlanVO createPlan(String employeeId, ActPlanRequest request) {
        String goal = trimToNull(request.getGoal());
        if (goal != null && goal.length() > MAX_GOAL) {
            throw new BusinessException("目标原话不能超过 " + MAX_GOAL + " 字");
        }
        String actionType = trimToNull(request.getActionType());
        Map<String, Object> params = request.getParams() == null ? Map.of() : request.getParams();
        if (actionType == null) {
            if (goal == null) {
                throw new BusinessException("请给 actionType，或用 goal 让 AI 解析");
            }
            AiActParseResponse parsed = parseByAi(goal);
            actionType = parsed.getActionType();
            params = parsed.getParams() == null ? Map.of() : parsed.getParams();
            if (actionType == null) {
                throw new BusinessException("没听懂要做什么：" + nullToDefault(parsed.getClarify(), "请说明动作"));
            }
        }
        ActionRegistry.requireSupported(actionType);

        List<Draft> drafts = buildDrafts(employeeId, actionType, params);
        if (drafts.isEmpty()) {
            throw new BusinessException("没有可执行的动作");
        }
        if (drafts.size() > ActionRegistry.MAX_STEPS) {
            throw new BusinessException("方案超过 " + ActionRegistry.MAX_STEPS + " 步，请分批处理");
        }

        String description = goal != null ? goal : defaultGoal(actionType, drafts.size());
        AiPlan plan = persist(employeeId, description, drafts);
        List<AiAction> actions = actionMapper.selectByRevision(plan.getId(), 1);
        log.info("Agent 方案生成: planId={}, userId={}, actionType={}, 步数={}, 其中转人工={}",
                plan.getId(), employeeId, actionType, drafts.size(),
                drafts.stream().filter(Draft::needsHuman).count());
        return toVO(plan, actions, true);
    }

    private List<Draft> buildDrafts(String employeeId, String actionType, Map<String, Object> params) {
        return switch (actionType) {
            case ActionRegistry.LEAVE_APPLY -> List.of(applyDraft(employeeId, params));
            case ActionRegistry.LEAVE_CANCEL -> List.of(cancelDraft(employeeId, params));
            case ActionRegistry.APPROVAL_BATCH -> batchDrafts(employeeId);
            case ActionRegistry.NOTICE_PUBLISH -> List.of(noticeDraft(params));
            default -> throw new BusinessException("不支持的动作：" + actionType);
        };
    }

    private Draft applyDraft(String employeeId, Map<String, Object> params) {
        Map<String, Object> p = ActionRegistry.validate(ActionRegistry.LEAVE_APPLY, params);
        String leaveType = (String) p.get("leaveType");
        String start = (String) p.get("startDate");
        String end = (String) p.get("endDate");
        long days = ActionRegistry.daysBetween(start, end);
        int year = ActionRegistry.parseDate("开始日期", start).getYear();
        String typeName = ApprovalAdvisor.leaveTypeLabel(leaveType);

        List<String> facts = new ArrayList<>();
        BigDecimal remaining = null;
        if ("annual".equals(leaveType)) {
            LeaveBalance account = balanceService.getAccount(employeeId, "annual", year);
            remaining = account == null ? balanceService.entitlement(employeeId) : account.remainingDays();
            if (BigDecimal.valueOf(days).compareTo(remaining) > 0) {
                throw new BusinessException("年假余额不足（剩余 " + ApprovalAdvisor.plain(remaining.doubleValue())
                        + " 天，本次 " + days + " 天）");
            }
            facts.add("年假余额：" + ApprovalAdvisor.plain(remaining.doubleValue()) + " 天");
        }
        LeaveRequest conflict = leaveRequestMapper.selectOverlapping(employeeId, start, end, "__none__");
        if (conflict != null) {
            throw new BusinessException("与已有请假（" + conflict.getStartDate() + " ~ " + conflict.getEndDate()
                    + "）时间重叠，冲突单：" + conflict.getId());
        }
        facts.add("时间冲突：无");

        LeaveApprovalService.Plan chainPlan = approvalService.plan(employeeId, leaveType, (int) days, start);
        int levels = chainPlan.steps() == null ? 0 : chainPlan.steps().size();
        if (levels == 0) {
            throw new BusinessException("审批链为空，不能提交");
        }
        List<String> labels = chainPlan.steps().stream().map(LeaveApprovalService.PlannedStep::label).toList();
        facts.add("审批链：" + levels + " 级（" + String.join(" → ", labels) + "）");

        String summary = "提交" + typeName + "：" + start + " ~ " + end + "（" + days + " 天）"
                + ("annual".equals(leaveType) ? "，扣 " + days + " 天" : "，不扣额度")
                + "，" + levels + " 级审批（" + String.join(" → ", labels) + "）";
        Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("summary", summary);
        preview.put("leaveType", leaveType);
        preview.put("leaveTypeName", typeName);
        preview.put("startDate", start);
        preview.put("endDate", end);
        preview.put("days", days);
        preview.put("deductDays", "annual".equals(leaveType) ? days : 0);
        preview.put("levels", levels);
        preview.put("chainLabels", labels);

        Map<String, Object> source = baseSource(employeeId);
        source.put("reason", p.get("reason"));
        source.put("facts", facts);
        source.put("leaveType", leaveType);
        source.put("days", days);
        source.put("startDate", start);
        source.put("endDate", end);

        String rationale = "额度/冲突/审批链校验通过；提交后进入 " + levels + " 级审批，额度在终审通过时才扣";
        return new Draft(ActionRegistry.LEAVE_APPLY, p, summary, rationale, source, preview, false, null);
    }

    private Draft cancelDraft(String employeeId, Map<String, Object> params) {
        Map<String, Object> p = ActionRegistry.validate(ActionRegistry.LEAVE_CANCEL, params);
        String leaveId = (String) p.get("leaveId");
        LeaveRequest leave = leaveRequestMapper.selectById(leaveId);
        if (leave == null) {
            throw new BusinessException("请假单不存在：" + leaveId);
        }
        if (!Objects.equals(leave.getEmployeeId(), employeeId)) {
            throw new PermissionDeniedException("只能撤回自己的请假");
        }
        boolean pending = LeaveStateMachine.PENDING.equals(leave.getStatus());
        boolean approved = LeaveStateMachine.APPROVED.equals(leave.getStatus());
        if (!pending && !approved) {
            throw new BusinessException("状态为 " + leave.getStatus() + " 的请假不能撤回");
        }
        String typeName = ApprovalAdvisor.leaveTypeLabel(leave.getLeaveType());
        String summary = "撤回请假单：" + typeName + " " + leave.getStartDate() + " ~ " + leave.getEndDate()
                + "（" + ApprovalAdvisor.plain(leave.getDurationDays() == null ? 0 : leave.getDurationDays())
                + " 天，当前 " + leave.getStatus() + "）";
        Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("summary", summary);
        preview.put("leaveId", leaveId);
        preview.put("leaveType", leave.getLeaveType());
        preview.put("currentStatus", leave.getStatus());
        preview.put("irreversible", true);
        preview.put("quotaRollback", approved && "annual".equals(leave.getLeaveType()));

        Map<String, Object> source = baseSource(employeeId);
        source.put("reason", leave.getReason());
        source.put("facts", List.of("当前状态：" + leave.getStatus(),
                approved ? "撤销已批准单会回滚额度" : "撤回 pending 单不动额度",
                "撤回后不可恢复"));

        String rationale = pending
                ? "撤回 pending 单：不动额度，审批链当前级及之后置 cancelled"
                : "撤销 approved 单：回滚已扣额度 " + ApprovalAdvisor.plain(
                        leave.getDurationDays() == null ? 0 : leave.getDurationDays()) + " 天";
        return new Draft(ActionRegistry.LEAVE_CANCEL, p, summary, rationale, source, preview, false, null);
    }

    private Draft noticeDraft(Map<String, Object> params) {
        Map<String, Object> p = ActionRegistry.validate(ActionRegistry.NOTICE_PUBLISH, params);
        String targetType = (String) p.get("targetType");
        int recipients;
        if ("specific".equals(targetType)) {
            @SuppressWarnings("unchecked")
            List<String> userIds = (List<String>) p.get("userIds");
            List<PeopleDirectory.Employee> found = directory.byUserIds(userIds);
            Set<String> foundUserIds = new LinkedHashSet<>();
            for (PeopleDirectory.Employee employee : found) {
                if (employee.userId() != null) {
                    foundUserIds.add(employee.userId());
                }
            }
            List<String> missing = userIds.stream().filter(uid -> !foundUserIds.contains(uid)).toList();
            if (!missing.isEmpty()) {
                throw new BusinessException("收件人不存在或已离职：" + String.join("、", missing));
            }
            recipients = userIds.size();
        } else {
            recipients = (int) directory.countActiveEmployees();
        }
        String summary = "向 " + recipients + " 人发布"
                + ("all".equals(targetType) ? "全员公告" : "定向通知") + "：" + p.get("title");
        Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("summary", summary);
        preview.put("title", p.get("title"));
        preview.put("content", p.get("content"));
        preview.put("contentFull", p.get("content"));
        preview.put("targetType", targetType);
        preview.put("recipients", recipients);

        Map<String, Object> source = new LinkedHashMap<>();
        source.put("facts", List.of("收件人数：" + recipients, "目标类型：" + targetType));
        source.put("title", p.get("title"));
        source.put("content", p.get("content"));

        String rationale = "all".equals(targetType)
                ? "全员公告：将发给 " + recipients + " 名在职员工，需强确认"
                : "定向通知：已核对 " + recipients + " 名收件人存在";
        return new Draft(ActionRegistry.NOTICE_PUBLISH, p, summary, rationale, source, preview, false, null);
    }

    /** 批量审批：每张待办一步；判定全部走规则，0 次模型调用。 */
    private List<Draft> batchDrafts(String employeeId) {
        List<LeaveRequest> pending = leaveService.pendingList(employeeId, 1, 50).getRecords();
        if (pending.isEmpty()) {
            throw new BusinessException("当前没有待办");
        }
        if (pending.size() > ActionRegistry.MAX_STEPS) {
            throw new BusinessException("待办 " + pending.size() + " 条，超过 "
                    + ActionRegistry.MAX_STEPS + " 步，请分批处理");
        }
        List<Draft> drafts = new ArrayList<>();
        for (LeaveRequest leave : pending) {
            drafts.add(batchDraft(leave));
        }
        return drafts;
    }

    private Draft batchDraft(LeaveRequest leave) {
        String employeeName = leave.getEmployeeName();
        String departmentName = leave.getDepartmentName();
        if (employeeName == null && leave.getEmployeeId() != null) {
            PeopleDirectory.Employee employee = directory.byId(leave.getEmployeeId());
            if (employee != null) {
                employeeName = employee.realName();
                departmentName = departmentName != null ? departmentName : deptName(employee.departmentId());
            }
        }

        boolean chainComplete = true;
        String chainProblem = null;
        if (leave.getChainJson() != null) {
            List<LeaveApprovalStep> steps = stepMapper.selectByLeave(leave.getId());
            int total = leave.getTotalLevels() == null ? 1 : leave.getTotalLevels();
            if (steps.isEmpty()) {
                chainComplete = false;
                chainProblem = "缺少逐级审批行";
            } else if (steps.size() != total) {
                chainComplete = false;
                chainProblem = "审批行 " + steps.size() + " 条，快照应为 " + total + " 级";
            } else {
                for (LeaveApprovalStep step : steps) {
                    if (step.getCandidatesJson() == null || step.getCandidatesJson().isBlank()) {
                        chainComplete = false;
                        chainProblem = "第 " + step.getLevel() + " 级没有候选人快照";
                        break;
                    }
                }
            }
        }

        BigDecimal remaining = null;
        if ("annual".equals(leave.getLeaveType())) {
            int year = LocalDate.parse(leave.getStartDate()).getYear();
            LeaveBalance account = balanceService.getAccount(leave.getEmployeeId(), "annual", year);
            remaining = account == null ? null : account.remainingDays();
        }
        LeaveRequest conflict = leaveRequestMapper.selectOverlapping(leave.getEmployeeId(),
                leave.getStartDate(), leave.getEndDate(), leave.getId());
        String conflictRange = conflict == null ? null
                : shortDate(conflict.getStartDate()) + "~" + shortDate(conflict.getEndDate());

        double days = leave.getDurationDays() == null ? 0 : leave.getDurationDays();
        ApprovalAdvisor.Facts facts = new ApprovalAdvisor.Facts(
                leave.getId(), employeeName, departmentName, leave.getLeaveType(), days,
                leave.getStartDate(), leave.getEndDate(), leave.getReason(),
                remaining, conflict == null ? null : conflict.getId(), conflictRange,
                chainComplete, chainProblem);
        ApprovalAdvisor.Advice advice = ApprovalAdvisor.advise(facts);

        String action = switch (advice.decision()) {
            case ApprovalAdvisor.APPROVE -> "通过";
            case ApprovalAdvisor.REJECT -> "驳回";
            default -> "转人工";
        };
        String typeName = ApprovalAdvisor.leaveTypeLabel(leave.getLeaveType());
        String summary = action + " " + nullToDefault(employeeName, "（未知申请人）") + " " + typeName + " "
                + shortDate(leave.getStartDate()) + "~" + shortDate(leave.getEndDate())
                + "（" + ApprovalAdvisor.plain(days) + " 天）";

        boolean needsHuman = ApprovalAdvisor.NEEDS_HUMAN.equals(advice.decision());
        Map<String, Object> params;
        if (needsHuman) {
            params = Map.of("items", List.of());
        } else {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("leaveId", leave.getId());
            item.put("decision", advice.decision());
            item.put("comment", truncate(advice.rationale(), ActionRegistry.MAX_REASON));
            params = Map.of("items", List.of(item));
        }

        Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("summary", summary);
        preview.put("leaveId", leave.getId());
        preview.put("employeeName", employeeName);
        preview.put("departmentName", departmentName);
        preview.put("leaveType", leave.getLeaveType());
        preview.put("leaveTypeName", typeName);
        preview.put("days", days);
        preview.put("startDate", leave.getStartDate());
        preview.put("endDate", leave.getEndDate());
        preview.put("decision", advice.decision());
        preview.put("needsHuman", needsHuman);

        Map<String, Object> source = new LinkedHashMap<>();
        source.put("reason", leave.getReason());
        source.put("facts", advice.facts());
        source.put("leaveId", leave.getId());
        source.put("employeeName", employeeName);
        source.put("departmentName", departmentName);
        source.put("leaveType", leave.getLeaveType());
        source.put("days", days);
        source.put("startDate", leave.getStartDate());
        source.put("endDate", leave.getEndDate());
        source.put("decision", advice.decision());

        String rationale = advice.rationale();
        return new Draft(ActionRegistry.APPROVAL_BATCH, params, summary, rationale, source, preview,
                needsHuman, needsHuman ? advice.error() : null);
    }

    private AiPlan persist(String employeeId, String goal, List<Draft> drafts) {
        String now = DB_DT.format(LocalDateTime.now());
        AiPlan plan = new AiPlan();
        plan.setId(TokenUtil.newUuid());
        plan.setUserId(employeeId);
        plan.setGoal(truncate(goal, MAX_GOAL));
        plan.setCurrentStep(1);
        plan.setRevision(1);
        plan.setStatus(AiPlan.PROPOSED);
        // 令牌在生成时就落库（便于演示脚本一次拿到），但执行仍要求 status=authorized，
        // 且 authorize 还要过「确认」二字——令牌本身不构成授权。
        plan.setAuthorizeToken(TokenUtil.newUuid());
        plan.setExpiresAt(DB_DT.format(LocalDateTime.now().plusMinutes(PLAN_TTL_MINUTES)));
        plan.setCreatedAt(now);
        plan.setUpdatedAt(now);
        plan.setStepsJson(Json.write(planSteps(drafts)));
        planMapper.insert(plan);

        AiPlanRevision revision = new AiPlanRevision();
        revision.setId(TokenUtil.newUuid());
        revision.setPlanId(plan.getId());
        revision.setRevision(1);
        revision.setStepsJson(Json.write(fullSteps(drafts)));
        revision.setEditedBy(AiPlanRevision.EDITED_BY_AI);
        revision.setCreatedAt(now);
        revisionMapper.insert(revision);

        for (int i = 0; i < drafts.size(); i++) {
            Draft draft = drafts.get(i);
            AiAction action = new AiAction();
            action.setId(TokenUtil.newUuid());
            action.setPlanId(plan.getId());
            action.setPlanRevision(1);
            action.setStepNo(i + 1);
            action.setUserId(employeeId);
            action.setActionType(draft.actionType());
            action.setParamsJson(Json.write(draft.params()));
            action.setPreviewJson(Json.write(draft.preview()));
            action.setSourceJson(Json.write(draft.source()));
            action.setRationale(truncate(draft.rationale(), MAX_RATIONALE));
            action.setStatus(draft.needsHuman() ? AiAction.NEEDS_HUMAN : AiAction.PROPOSED);
            action.setIdempotencyKey(plan.getId() + ":" + (i + 1));
            action.setError(truncate(draft.error(), 500));
            action.setCreatedAt(now);
            actionMapper.insert(action);
        }
        return plan;
    }

    // ================================================================ 查询 / 修订

    @Override
    public ActPlanVO getPlan(String planId, String employeeId) {
        AiPlan plan = requireOwnPlan(planId, employeeId);
        expireIfNeeded(plan);
        List<AiAction> actions = actionMapper.selectByRevision(plan.getId(), plan.getRevision());
        return toVO(plan, actions, false);
    }

    @Override
    public ActPlanVO reviseByText(String planId, String employeeId, String text) {
        AiPlan plan = requireOwnPlan(planId, employeeId);
        requireProposed(plan);
        if (trimToNull(text) == null) {
            throw new BusinessException("请说明要改哪一步、改成什么");
        }
        List<AiAction> actions = actionMapper.selectByRevision(plan.getId(), plan.getRevision());
        AiActReviseRequest request = new AiActReviseRequest();
        request.setGoal(plan.getGoal());
        request.setSteps(fullStepsOf(actions));
        request.setText(text);
        AiActReviseResponse response;
        try {
            Result<AiActReviseResponse> result = aiActClient.revise(request);
            if (result == null || result.getData() == null) {
                throw new BusinessException("修订服务没有返回结果");
            }
            response = result.getData();
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException("修订服务不可用：" + e.getMessage());
        }
        if (response.getPatch() == null || response.getPatch().isEmpty()) {
            throw new BusinessException("没听懂怎么改：" + nullToDefault(response.getReason(), "请换一种说法"));
        }
        return applyPatches(plan, response.getPatch());
    }

    @Override
    public ActPlanVO reviseBySteps(String planId, String employeeId, List<AiActPatch> steps) {
        AiPlan plan = requireOwnPlan(planId, employeeId);
        requireProposed(plan);
        if (steps == null || steps.isEmpty()) {
            throw new BusinessException("没有要修改的步骤");
        }
        return applyPatches(plan, steps);
    }

    private ActPlanVO applyPatches(AiPlan plan, List<AiActPatch> patches) {
        List<AiAction> actions = actionMapper.selectByRevision(plan.getId(), plan.getRevision());
        Map<Integer, AiAction> byStep = new LinkedHashMap<>();
        for (AiAction action : actions) {
            byStep.put(action.getStepNo(), action);
        }
        Map<Integer, AiActPatch> patchByStep = new LinkedHashMap<>();
        for (AiActPatch patch : patches) {
            if (patch.getStepNo() == null) {
                throw new BusinessException("patch 缺 stepNo");
            }
            if (!byStep.containsKey(patch.getStepNo())) {
                throw new BusinessException("方案里没有第 " + patch.getStepNo() + " 步");
            }
            patchByStep.put(patch.getStepNo(), patch);
        }
        if (patchByStep.isEmpty()) {
            throw new BusinessException("没有要修改的步骤");
        }
        int newRevision = plan.getRevision() + 1;

        // 按 stepNo 把 patch 合并进「整份」方案：没提到的步原样保留。
        // 页面直改可能只传一步、对话式 revise 也只会回被改步的 patch，
        // 若这里只拿 patch 建结果，方案就会被裁成一步。
        List<Draft> merged = new ArrayList<>();
        List<AiAction> mergedActions = new ArrayList<>();
        for (AiAction action : actions) {
            AiActPatch patch = patchByStep.get(action.getStepNo());
            merged.add(patch == null ? draftsOf(List.of(action)).get(0) : patchedDraft(action, patch));
            mergedActions.add(action);
        }
        String stepsJson = Json.write(planSteps(merged));
        if (planMapper.bumpRevision(plan.getId(), plan.getRevision(), stepsJson, 1) == 0) {
            throw new BusinessException("方案已变更，请刷新后重试");
        }

        // 全量升版本：所有步都挂到 newRevision 上，未改的步只换版本号、字段原样带过去。
        // 这样 selectByRevision(planId, plan.getRevision()).size() 才等于步骤数，
        // 不会出现「steps_json 是全的、ai_action 只剩一步」。
        String now = DB_DT.format(LocalDateTime.now());
        for (int i = 0; i < mergedActions.size(); i++) {
            AiAction action = mergedActions.get(i);
            Draft draft = merged.get(i);
            action.setPlanRevision(newRevision);
            action.setParamsJson(Json.write(draft.params()));
            action.setPreviewJson(Json.write(draft.preview()));
            action.setSourceJson(Json.write(draft.source()));
            action.setRationale(truncate(draft.rationale(), MAX_RATIONALE));
            action.setStatus(draft.needsHuman() ? AiAction.NEEDS_HUMAN : AiAction.PROPOSED);
            action.setError(truncate(draft.error(), 500));
            actionMapper.updateById(action);
        }

        AiPlanRevision revision = new AiPlanRevision();
        revision.setId(TokenUtil.newUuid());
        revision.setPlanId(plan.getId());
        revision.setRevision(newRevision);
        // 版本快照与 ai_action 用同一份合并结果，二者必须一致
        revision.setStepsJson(Json.write(fullSteps(merged)));
        revision.setEditedBy(AiPlanRevision.EDITED_BY_USER);
        revision.setCreatedAt(now);
        revisionMapper.insert(revision);

        AiPlan fresh = planMapper.selectById(plan.getId());
        List<AiAction> freshActions = actionMapper.selectByRevision(fresh.getId(), fresh.getRevision());
        if (freshActions.size() != merged.size()) {
            throw new BusinessException("方案步骤数据不一致（" + freshActions.size() + "/" + merged.size()
                    + "），请刷新后重试");
        }
        log.info("Agent 方案修订: planId={}, revision={}→{}, 改动步数={}, 总步数={}",
                plan.getId(), plan.getRevision(), newRevision, patchByStep.size(), merged.size());
        return toVO(fresh, freshActions, false);
    }

    /** 按一条 patch 生成改动后的 Draft：参数、原因、标题联动刷新。 */
    private Draft patchedDraft(AiAction action, AiActPatch patch) {
        if (patch.getAction() != null && !patch.getAction().isBlank()
                && !patch.getAction().equals(action.getActionType())) {
            throw new BusinessException("第 " + patch.getStepNo() + " 步的动作类型不能改");
        }
        Map<String, Object> currentParams = map(action.getParamsJson());
        boolean paramsChanged = patch.getParams() != null && !patch.getParams().isEmpty();
        Map<String, Object> params = paramsChanged ? patch.getParams() : currentParams;
        Map<String, Object> validated = paramsChanged
                ? ActionRegistry.validate(action.getActionType(), params) : params;
        Map<String, Object> preview = map(action.getPreviewJson());
        Map<String, Object> source = map(action.getSourceJson());
        String summary = string(preview.get("summary"));
        String rationale = patch.getRationale() == null || patch.getRationale().isBlank()
                ? action.getRationale() : truncate(patch.getRationale().trim(), MAX_RATIONALE);
        boolean needsHuman = AiAction.NEEDS_HUMAN.equals(action.getStatus()) && !paramsChanged;

        if (ActionRegistry.APPROVAL_BATCH.equals(action.getActionType())) {
            if (paramsChanged) {
                // 用户改的审批决定：只允许改自己待办里的单，且必须仍是 pending
                Object raw = validated.get("items");
                if (!(raw instanceof List<?> items) || items.isEmpty()) {
                    throw new BusinessException("第 " + patch.getStepNo() + " 步没有有效的审批条目");
                }
                for (Object value : items) {
                    if (!(value instanceof Map<?, ?> item)) {
                        continue;
                    }
                    String leaveId = item.get("leaveId") == null ? null : item.get("leaveId").toString();
                    LeaveRequest leave = leaveId == null ? null : leaveRequestMapper.selectById(leaveId);
                    if (leave == null) {
                        throw new BusinessException("第 " + patch.getStepNo() + " 步的请假单不存在：" + leaveId);
                    }
                    if (!LeaveStateMachine.PENDING.equals(leave.getStatus())) {
                        throw new BusinessException("请假单 " + leaveId + " 已不是 pending，不能改动");
                    }
                    String expected = string(preview.get("leaveId"));
                    if (expected != null && !expected.equals(leaveId)) {
                        throw new BusinessException("第 " + patch.getStepNo() + " 步只能改本步的单据（"
                                + expected + "），不能换成 " + leaveId);
                    }
                }
                Map<String, Object> first = firstItem(validated);
                if (first != null) {
                    preview.put("decision", first.get("decision"));
                    preview.put("needsHuman", false);
                    // 改判后标题跟着变：通过 X → 驳回 X，不能和 preview.decision 打架
                    summary = approvalSummary(preview, validated);
                    if (patch.getRationale() == null || patch.getRationale().isBlank()) {
                        String comment = trimToNull(string(first.get("comment")));
                        rationale = "用户改为" + decisionLabel(string(preview.get("decision")))
                                + "：" + nullToDefault(comment, "用户手动改判");
                    }
                }
            }
        } else if (ActionRegistry.LEAVE_APPLY.equals(action.getActionType())) {
            Draft refreshed = applyDraft(action.getUserId(), validated);
            summary = refreshed.summary();
            preview = refreshed.preview();
            source = refreshed.source();
            if (patch.getRationale() == null || patch.getRationale().isBlank()) {
                rationale = refreshed.rationale();
            }
        } else if (ActionRegistry.LEAVE_CANCEL.equals(action.getActionType())) {
            Draft refreshed = cancelDraft(action.getUserId(), validated);
            summary = refreshed.summary();
            preview = refreshed.preview();
            source = refreshed.source();
            if (patch.getRationale() == null || patch.getRationale().isBlank()) {
                rationale = refreshed.rationale();
            }
        } else if (ActionRegistry.NOTICE_PUBLISH.equals(action.getActionType())) {
            Draft refreshed = noticeDraft(validated);
            summary = refreshed.summary();
            preview = refreshed.preview();
            source = refreshed.source();
            if (patch.getRationale() == null || patch.getRationale().isBlank()) {
                rationale = refreshed.rationale();
            }
        }
        // 标题以 summary 为准回写 preview：不然改判后 preview.summary 还是旧的「通过」
        if (summary != null) {
            preview.put("summary", summary);
        }
        return new Draft(action.getActionType(), validated, summary, rationale, source, preview,
                needsHuman, needsHuman ? action.getError() : null);
    }

    /** 改判后按 preview 里的事实重拼标题，格式与 batchDraft 一致。 */
    private static String approvalSummary(Map<String, Object> preview, Map<String, Object> params) {
        Map<String, Object> first = firstItem(params);
        String decision = first == null ? null : string(first.get("decision"));
        String verb = switch (decision == null ? "" : decision) {
            case ApprovalAdvisor.APPROVE -> "通过";
            case ApprovalAdvisor.REJECT -> "驳回";
            default -> null;
        };
        if (verb == null) {
            return string(preview.get("summary"));
        }
        String employeeName = nullToDefault(string(preview.get("employeeName")), "（未知申请人）");
        String typeName = nullToDefault(string(preview.get("leaveTypeName")), "请假");
        String start = string(preview.get("startDate"));
        String end = string(preview.get("endDate"));
        if (start == null || end == null || !(preview.get("days") instanceof Number number)) {
            return verb + " " + employeeName;
        }
        return verb + " " + employeeName + " " + typeName + " " + shortDate(start) + "~" + shortDate(end)
                + "（" + ApprovalAdvisor.plain(number.doubleValue()) + " 天）";
    }

    // ================================================================ 授权 / 执行

    @Override
    public ActPlanVO authorize(String planId, String employeeId, String confirmText) {
        AiPlan plan = requireOwnPlan(planId, employeeId);
        if (AiPlan.AUTHORIZED.equals(plan.getStatus())) {
            // 重复授权 = 刷新页面后取回令牌：令牌过期就重签并重置 5 分钟窗口，状态不变
            expireIfNeeded(plan);
            List<AiAction> actions = actionMapper.selectByRevision(plan.getId(), plan.getRevision());
            if (requireConfirm(actions) && !CONFIRM_WORD.equals(trimToNull(confirmText))) {
                throw new BusinessException("该方案含需要强确认的动作（通过审批 / 全员公告），请手动输入「"
                        + CONFIRM_WORD + "」");
            }
            boolean tokenExpired = plan.getAuthorizedAt() == null
                    || LocalDateTime.parse(plan.getAuthorizedAt(), DB_DT)
                    .plusMinutes(TOKEN_TTL_MINUTES).isBefore(LocalDateTime.now());
            if (plan.getAuthorizeToken() == null || plan.getAuthorizeToken().isBlank() || tokenExpired) {
                String fresh = TokenUtil.newUuid();
                if (planMapper.reauthorize(plan.getId(), fresh) == 0) {
                    throw new BusinessException("方案状态已变更，请刷新后重试");
                }
                log.info("Agent 方案重新授权: planId={}, userId={}, 原令牌已过期={}",
                        plan.getId(), employeeId, tokenExpired);
            }
            AiPlan current = planMapper.selectById(plan.getId());
            return toVO(current, actions, true);
        }
        if (!AiPlan.PROPOSED.equals(plan.getStatus())) {
            throw new BusinessException("方案已授权，请重新生成");
        }
        expireIfNeeded(plan);
        List<AiAction> actions = actionMapper.selectByRevision(plan.getId(), plan.getRevision());
        if (requireConfirm(actions) && !CONFIRM_WORD.equals(trimToNull(confirmText))) {
            throw new BusinessException("该方案含需要强确认的动作（通过审批 / 全员公告），请手动输入「"
                    + CONFIRM_WORD + "」");
        }
        String token = plan.getAuthorizeToken() == null || plan.getAuthorizeToken().isBlank()
                ? TokenUtil.newUuid() : plan.getAuthorizeToken();
        if (planMapper.authorize(plan.getId(), AiPlan.PROPOSED, AiPlan.AUTHORIZED, token) == 0) {
            throw new BusinessException("方案状态已变更，请刷新后重试");
        }
        AiPlan fresh = planMapper.selectById(plan.getId());
        log.info("Agent 方案授权: planId={}, userId={}, requireConfirm={}",
                plan.getId(), employeeId, requireConfirm(actions));
        return toVO(fresh, actions, true);
    }

    @Override
    public ActExecuteResultVO execute(String planId, String employeeId, String operatorRole,
                                      ActExecuteRequest request) {
        AiPlan plan = requireOwnPlan(planId, employeeId);
        if (!AiPlan.AUTHORIZED.equals(plan.getStatus()) && !AiPlan.RUNNING.equals(plan.getStatus())) {
            throw new BusinessException("方案状态为 " + plan.getStatus() + "，不能执行");
        }
        expireIfNeeded(plan);
        String token = request == null ? null : trimToNull(request.getAuthorizeToken());
        if (token == null || !token.equals(plan.getAuthorizeToken())) {
            throw new BusinessException("授权令牌不匹配，请重新授权");
        }
        if (plan.getAuthorizedAt() == null) {
            throw new BusinessException("方案尚未授权，请先授权");
        }
        LocalDateTime authorizedAt = LocalDateTime.parse(plan.getAuthorizedAt(), DB_DT);
        if (authorizedAt.plusMinutes(TOKEN_TTL_MINUTES).isBefore(LocalDateTime.now())) {
            throw new BusinessException("授权令牌已过期（" + TOKEN_TTL_MINUTES + " 分钟），请重新授权");
        }

        planMapper.transition(plan.getId(), AiPlan.AUTHORIZED, AiPlan.RUNNING);
        int fromStep = request.getFromStep() == null ? 1 : Math.max(1, request.getFromStep());
        List<AiAction> actions = actionMapper.selectByRevision(plan.getId(), plan.getRevision());

        List<ActStepResultVO> results = new ArrayList<>();
        List<Integer> needsHuman = new ArrayList<>();
        Integer stoppedAt = null;
        int nextStep = 1;

        for (AiAction action : actions) {
            if (action.getStepNo() < fromStep) {
                continue;
            }
            nextStep = Math.max(nextStep, action.getStepNo() + 1);
            if (AiAction.NEEDS_HUMAN.equals(action.getStatus())) {
                needsHuman.add(action.getStepNo());
                results.add(result(action, "needs_human", null,
                        "转人工，未处理：" + nullToDefault(action.getError(), "事实不足")));
                continue;
            }
            if (!AiAction.PROPOSED.equals(action.getStatus())) {
                results.add(result(action, "skipped", null,
                        "该动作已处理（当前状态 " + action.getStatus() + "）"));
                continue;
            }
            if (actionMapper.claim(action.getId()) == 0) {
                results.add(result(action, "skipped", null, "该动作已被其它请求处理"));
                continue;
            }
            try {
                ActExecutor.Outcome outcome = executor.execute(action, employeeId, operatorRole);
                actionMapper.markExecuted(action.getId(),
                        outcome.after() == null ? null : Json.write(outcome.after()));
                results.add(result(action, "executed", outcome.after(), null));
            } catch (Exception e) {
                String error = truncate(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(), 500);
                actionMapper.markFailed(action.getId(), error);
                results.add(result(action, "failed", null, error));
                stoppedAt = action.getStepNo();
                log.warn("Agent 执行失败并停在该步: planId={}, stepNo={}, error={}",
                        plan.getId(), action.getStepNo(), error);
                break;
            }
        }

        planMapper.updateCurrentStep(plan.getId(), nextStep);
        List<AiAction> fresh = actionMapper.selectByRevision(plan.getId(), plan.getRevision());
        boolean remaining = fresh.stream().anyMatch(a -> AiAction.PROPOSED.equals(a.getStatus())
                || AiAction.RUNNING.equals(a.getStatus()));
        if (stoppedAt == null && !remaining) {
            planMapper.finish(plan.getId());
        }
        AiPlan after = planMapper.selectById(plan.getId());

        ActExecuteResultVO vo = new ActExecuteResultVO();
        vo.setPlanId(plan.getId());
        vo.setStatus(after.getStatus());
        vo.setExecuted(results);
        vo.setStoppedAt(stoppedAt);
        vo.setNeedsHuman(needsHuman);
        log.info("Agent 方案执行: planId={}, 状态={}, 执行 {} 步, 停在哪步={}, 转人工={}",
                plan.getId(), after.getStatus(), results.size(), stoppedAt, needsHuman);
        return vo;
    }

    @Override
    public ActStepVO compensate(String actionId, String employeeId, String operatorRole) {
        AiAction action = actionMapper.selectById(actionId);
        if (action == null) {
            throw new BusinessException("动作不存在：" + actionId);
        }
        AiPlan plan = requireOwnPlan(action.getPlanId(), employeeId);
        if (!AiAction.EXECUTED.equals(action.getStatus())) {
            throw new BusinessException("该动作状态为 " + action.getStatus() + "，不能撤回");
        }
        Map<String, Object> after = map(action.getAfterJson());
        Map<String, Object> compensation = new LinkedHashMap<>();
        switch (action.getActionType()) {
            case ActionRegistry.LEAVE_APPLY -> {
                String leaveId = string(after.get("leaveId"));
                if (leaveId == null) {
                    throw new BusinessException("账本里没有 leaveId，无法撤回");
                }
                leaveService.cancel(leaveId, employeeId, operatorRole, "Agent 动作补偿：撤回 AI 提交的请假");
                compensation.put("action", ActionRegistry.LEAVE_CANCEL);
                compensation.put("leaveId", leaveId);
            }
            case ActionRegistry.NOTICE_PUBLISH -> {
                String notificationId = string(after.get("notificationId"));
                if (notificationId == null) {
                    throw new BusinessException("账本里没有 notificationId，无法撤回");
                }
                List<NotificationUser> receipts = notificationUserMapper.selectList(
                        new QueryWrapper<NotificationUser>().eq("notification_id", notificationId));
                boolean read = receipts.stream().anyMatch(r -> r.getIsRead() != null && r.getIsRead() == 1);
                if (read) {
                    throw new BusinessException("已有收件人查看，不能撤回");
                }
                notificationUserMapper.delete(new QueryWrapper<NotificationUser>()
                        .eq("notification_id", notificationId));
                notificationMapper.deleteById(notificationId);
                compensation.put("action", "deleteNotification");
                compensation.put("notificationId", notificationId);
                compensation.put("deletedReceipts", receipts.size());
            }
            case ActionRegistry.LEAVE_CANCEL -> throw new BusinessException(
                    "撤回动作不可撤回：撤回后不可恢复，且账本已记 before/after");
            case ActionRegistry.APPROVAL_BATCH -> throw new BusinessException(
                    "审批动作不可撤回：审批结果已落库（账本已记 before/after）");
            default -> throw new BusinessException("该动作不可撤回：" + action.getActionType());
        }
        actionMapper.markCompensated(action.getId(), Json.write(compensation));
        log.info("Agent 动作补偿: actionId={}, type={}, planId={}, userId={}",
                actionId, action.getActionType(), plan.getId(), employeeId);
        AiAction fresh = actionMapper.selectById(actionId);
        return toStepVO(fresh, 0);
    }

    // ================================================================ 内部

    private AiPlan requireOwnPlan(String planId, String employeeId) {
        AiPlan plan = planMapper.selectById(planId);
        if (plan == null) {
            throw new BusinessException("方案不存在：" + planId);
        }
        if (!Objects.equals(plan.getUserId(), employeeId)) {
            throw new PermissionDeniedException("不能操作别人的方案");
        }
        return plan;
    }

    private void requireProposed(AiPlan plan) {
        if (!AiPlan.PROPOSED.equals(plan.getStatus())) {
            throw new BusinessException("方案已授权，请重新生成");
        }
        expireIfNeeded(plan);
    }

    private void expireIfNeeded(AiPlan plan) {
        if (plan.getExpiresAt() == null) {
            return;
        }
        LocalDateTime expiresAt = LocalDateTime.parse(plan.getExpiresAt(), DB_DT);
        if (!expiresAt.isAfter(LocalDateTime.now())) {
            if (AiPlan.PROPOSED.equals(plan.getStatus()) || AiPlan.AUTHORIZED.equals(plan.getStatus())) {
                planMapper.expire(plan.getId());
            }
            throw new BusinessException("方案已过期（" + PLAN_TTL_MINUTES + " 分钟），请重新生成");
        }
    }

    private AiActParseResponse parseByAi(String goal) {
        try {
            Result<AiActParseResponse> result = aiActClient.parse(
                    new com.example.oa.common.dto.AiActParseRequest() {
                        {
                            setText(goal);
                        }
                    });
            if (result == null || result.getData() == null) {
                throw new BusinessException("解析服务没有返回结果");
            }
            return result.getData();
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException("解析服务不可用：" + e.getMessage());
        }
    }

    private boolean requireConfirm(List<AiAction> actions) {
        for (AiAction action : actions) {
            if (ActionRegistry.NOTICE_PUBLISH.equals(action.getActionType())
                    && "all".equals(string(map(action.getParamsJson()).get("targetType")))) {
                // 全员公告是「危险动作」：不是禁止，而是强确认（plans/71 §七）
                return true;
            }
            if (!ActionRegistry.APPROVAL_BATCH.equals(action.getActionType())) {
                continue;
            }
            Object raw = map(action.getParamsJson()).get("items");
            if (!(raw instanceof List<?> items)) {
                continue;
            }
            for (Object value : items) {
                if (value instanceof Map<?, ?> item && "approve".equals(string(item.get("decision")))) {
                    return true;
                }
            }
        }
        return false;
    }

    private ActPlanVO toVO(AiPlan plan, List<AiAction> actions, boolean includeToken) {
        ActPlanVO vo = new ActPlanVO();
        vo.setPlanId(plan.getId());
        vo.setGoal(plan.getGoal());
        vo.setStatus(plan.getStatus());
        vo.setRevision(plan.getRevision());
        vo.setCurrentStep(plan.getCurrentStep());
        vo.setCreatedAt(plan.getCreatedAt());
        vo.setExpiresAt(plan.getExpiresAt());
        vo.setAuthorizedAt(plan.getAuthorizedAt());
        vo.setExecutedAt(plan.getExecutedAt());
        vo.setAuthorizeToken(includeToken ? plan.getAuthorizeToken() : null);
        if (plan.getAuthorizedAt() != null) {
            vo.setAuthorizeExpiresAt(DB_DT.format(
                    LocalDateTime.parse(plan.getAuthorizedAt(), DB_DT).plusMinutes(TOKEN_TTL_MINUTES)));
        }
        vo.setRequireConfirm(requireConfirm(actions));
        List<ActStepVO> steps = new ArrayList<>();
        List<Integer> needsHuman = new ArrayList<>();
        for (AiAction action : actions) {
            steps.add(toStepVO(action, action.getStepNo()));
            if (AiAction.NEEDS_HUMAN.equals(action.getStatus())) {
                needsHuman.add(action.getStepNo());
            }
        }
        vo.setSteps(steps);
        vo.setNeedsHuman(needsHuman);
        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put("modelCalls", 0);
        extra.put("reasonPolicy", "规则判定 + 模板拼接原因；原文原样返回，不经模型");
        vo.setExtra(extra);
        return vo;
    }

    private ActStepVO toStepVO(AiAction action, int stepNo) {
        ActStepVO step = new ActStepVO();
        step.setActionId(action.getId());
        step.setNo(stepNo == 0 ? action.getStepNo() : stepNo);
        step.setActionType(action.getActionType());
        step.setStatus(action.getStatus());
        Map<String, Object> preview = map(action.getPreviewJson());
        step.setSummary(string(preview.get("summary")));
        step.setRationale(action.getRationale());
        step.setParams(map(action.getParamsJson()));
        step.setPreview(preview);
        step.setSource(map(action.getSourceJson()));
        step.setBefore(mapOrNull(action.getBeforeJson()));
        step.setAfter(mapOrNull(action.getAfterJson()));
        step.setCompensation(mapOrNull(action.getCompensationJson()));
        step.setError(action.getError());
        return step;
    }

    private ActStepResultVO result(AiAction action, String status, Object result, String error) {
        ActStepResultVO vo = new ActStepResultVO();
        vo.setStepNo(action.getStepNo());
        vo.setActionType(action.getActionType());
        vo.setStatus(status);
        vo.setResult(result);
        vo.setError(error);
        return vo;
    }

    private List<Map<String, Object>> planSteps(List<Draft> drafts) {
        List<Map<String, Object>> steps = new ArrayList<>();
        for (int i = 0; i < drafts.size(); i++) {
            Draft draft = drafts.get(i);
            Map<String, Object> step = new LinkedHashMap<>();
            step.put("no", i + 1);
            step.put("action", draft.actionType());
            step.put("summary", draft.summary());
            step.put("status", draft.needsHuman() ? AiAction.NEEDS_HUMAN : AiAction.PROPOSED);
            steps.add(step);
        }
        return steps;
    }

    private List<Map<String, Object>> fullSteps(List<Draft> drafts) {
        List<Map<String, Object>> steps = new ArrayList<>();
        for (int i = 0; i < drafts.size(); i++) {
            Draft draft = drafts.get(i);
            Map<String, Object> step = new LinkedHashMap<>();
            step.put("no", i + 1);
            step.put("action", draft.actionType());
            step.put("summary", draft.summary());
            step.put("rationale", draft.rationale());
            step.put("params", draft.params());
            step.put("preview", draft.preview());
            step.put("source", draft.source());
            step.put("status", draft.needsHuman() ? AiAction.NEEDS_HUMAN : AiAction.PROPOSED);
            steps.add(step);
        }
        return steps;
    }

    private List<Map<String, Object>> fullStepsOf(List<AiAction> actions) {
        List<Map<String, Object>> steps = new ArrayList<>();
        for (AiAction action : actions) {
            Map<String, Object> preview = map(action.getPreviewJson());
            Map<String, Object> step = new LinkedHashMap<>();
            step.put("no", action.getStepNo());
            step.put("action", action.getActionType());
            step.put("summary", string(preview.get("summary")));
            step.put("rationale", action.getRationale());
            step.put("params", map(action.getParamsJson()));
            step.put("preview", preview);
            step.put("source", map(action.getSourceJson()));
            step.put("status", action.getStatus());
            steps.add(step);
        }
        return steps;
    }

    private List<Draft> draftsOf(List<AiAction> actions) {
        List<Draft> drafts = new ArrayList<>();
        for (AiAction action : actions) {
            Map<String, Object> preview = map(action.getPreviewJson());
            drafts.add(new Draft(action.getActionType(), map(action.getParamsJson()),
                    string(preview.get("summary")), action.getRationale(), map(action.getSourceJson()),
                    preview, AiAction.NEEDS_HUMAN.equals(action.getStatus()), action.getError()));
        }
        return drafts;
    }

    private Map<String, Object> baseSource(String employeeId) {
        Map<String, Object> source = new LinkedHashMap<>();
        PeopleDirectory.Employee employee = directory.byId(employeeId);
        if (employee != null) {
            source.put("employeeName", employee.realName());
            source.put("departmentName", deptName(employee.departmentId()));
        }
        return source;
    }

    private String deptName(String departmentId) {
        if (departmentId == null || departmentId.isBlank()) {
            return null;
        }
        PeopleDirectory.Department department = directory.department(departmentId);
        return department == null ? null : department.name();
    }

    private String defaultGoal(String actionType, int steps) {
        return switch (actionType) {
            case ActionRegistry.APPROVAL_BATCH -> "批量处理我的待办（" + steps + " 条）";
            case ActionRegistry.LEAVE_APPLY -> "提交一条请假";
            case ActionRegistry.LEAVE_CANCEL -> "撤回一条请假";
            case ActionRegistry.NOTICE_PUBLISH -> "发布一条通知";
            default -> actionType;
        };
    }

    private static Map<String, Object> firstItem(Map<String, Object> params) {
        Object raw = params.get("items");
        if (raw instanceof List<?> items && !items.isEmpty() && items.get(0) instanceof Map<?, ?> item) {
            Map<String, Object> out = new LinkedHashMap<>();
            item.forEach((k, v) -> out.put(String.valueOf(k), v));
            return out;
        }
        return null;
    }

    /** 在改动列表里按步号找下标（-1 表示这一步没改）。 */
    private static int indexOfStep(List<AiAction> actions, int stepNo) {
        for (int i = 0; i < actions.size(); i++) {
            if (actions.get(i).getStepNo() == stepNo) {
                return i;
            }
        }
        return -1;
    }

    private static String decisionLabel(String decision) {
        if ("approve".equals(decision)) {
            return "通过";
        }
        if ("reject".equals(decision)) {
            return "驳回";
        }
        return "转人工";
    }

    private static String shortDate(String date) {
        if (date == null || date.length() < 10) {
            return String.valueOf(date);
        }
        return MM_DD.format(LocalDate.parse(date.substring(0, 10)));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(String json) {
        if (json == null || json.isBlank()) {
            return new LinkedHashMap<>();
        }
        Map<String, Object> value = Json.read(json, Map.class);
        return value == null ? new LinkedHashMap<>() : value;
    }

    private static Map<String, Object> mapOrNull(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        return map(json);
    }

    private static String string(Object value) {
        return value == null ? null : value.toString();
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String nullToDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
