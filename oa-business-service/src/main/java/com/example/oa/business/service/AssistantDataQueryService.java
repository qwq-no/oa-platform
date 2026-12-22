package com.example.oa.business.service;

import com.example.oa.business.context.UserContext;
import com.example.oa.business.feign.AiActClient;
import com.example.oa.business.feign.EmployeeFeignClient;
import com.example.oa.business.pojo.dto.EmployeeInternalDTO;
import com.example.oa.business.pojo.vo.AssistantDataQueryVO;
import com.example.oa.business.semantic.dto.SemanticQueryRequest;
import com.example.oa.business.semantic.service.SemanticQueryService;
import com.example.oa.business.semantic.support.SemanticRequestException;
import com.example.oa.business.semantic.vo.SemanticQueryResultVO;
import com.example.oa.business.support.DataScopeService;
import com.example.oa.common.dto.AiActQueryPlanRequest;
import com.example.oa.common.dto.AiActQueryPlanResponse;
import com.example.oa.common.result.Result;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * B121/B124/B126：AI 助手的受限数据查询（员工 / 考勤 / 请假 / 假期额度明细，以及考勤统计）。
 * <p>
 * 顺序固定：取登录态 scope → 模型只负责把问题变成计划 → 后端校验范围与白名单 →
 * 按登录态重算员工 id 集合并强制加 {@code id in (...)}（员工）或 {@code employee_id in (...)}
 * （考勤/请假/额度）→ 调既有语义查询（≤200 行）→ 用查询行拼答案。
 * 模型无权决定数据范围，也不把模型文字当成答案；超范围/跨部门/降级都绝不调用语义查询或统计服务。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AssistantDataQueryService {

    static final String SELF = "self";
    static final String DEPARTMENT = "department";
    static final String COMPANY = "company";
    static final String UNSPECIFIED = "unspecified";
    static final String ATTENDANCE_RECORD = "attendance_record";
    static final String LEAVE_REQUEST = "leave_request";
    static final String LEAVE_BALANCE = "leave_balance";
    static final String ATTENDANCE_STATS = "attendance_stats";
    private static final String ATTENDANCE_STATS_LABEL = "考勤统计";

    static final String ANSWER_GUIDANCE =
            "暂时无法理解要查的员工范围/条件，请说明本人、本部门还是全公司。";
    private static final Map<String, String> ENTITY_LABELS = Map.of(
            "employee", "员工",
            ATTENDANCE_RECORD, "考勤记录",
            LEAVE_REQUEST, "请假记录",
            LEAVE_BALANCE, "假期额度");
    private static final Map<String, Set<String>> ALLOWED_FIELDS = Map.of(
            "employee", Set.of("real_name", "employee_no", "position", "status"),
            ATTENDANCE_RECORD, Set.of("real_name", "employee_no", "check_in_date", "check_in_time",
                    "check_in_type", "time_label"),
            LEAVE_REQUEST, Set.of("real_name", "employee_no", "leave_type", "status", "start_date",
                    "end_date", "duration_days"),
            LEAVE_BALANCE, Set.of("real_name", "employee_no", "leave_type", "year", "total_days",
                    "used_days", "remaining_days"));
    private static final Set<String> IDENTITY_FIELDS = Set.of("id", "department_id", "employee_id");
    private static final Set<String> ALLOWED_OPS =
            Set.of("eq", "ne", "gt", "gte", "lt", "lte", "in", "not_in", "contains");

    private final AiActClient aiActClient;
    private final SemanticQueryService semanticQueryService;
    private final DataScopeService dataScopeService;
    private final EmployeeFeignClient employeeFeignClient;
    private final AssistantAttendanceStatsService attendanceStatsService;

    public AssistantDataQueryVO query(String employeeId, String text) {
        int actualScope = actualScope();
        AssistantDataQueryVO vo = base(actualScope);
        if (employeeId == null || employeeId.isBlank()) {
            vo.setAnswer(scopePrefix(actualScope) + "无法确定当前登录员工，请重新登录后再查询。");
            return vo;
        }

        String deptName = currentDepartmentName(employeeId);
        AiActQueryPlanResponse plan;
        try {
            AiActQueryPlanRequest planRequest = new AiActQueryPlanRequest();
            planRequest.setText(text);
            planRequest.setScopeLabel(scopeLabel(actualScope));
            planRequest.setDeptName(deptName);
            planRequest.setToday(LocalDate.now().toString());
            Result<AiActQueryPlanResponse> result = aiActClient.queryPlan(planRequest);
            plan = result == null || result.getCode() == null || result.getCode() != 1
                    ? null : result.getData();
        } catch (Exception e) {
            log.warn("员工查询计划调用失败，不查数: {}", e.getMessage());
            plan = null;
        }
        if (plan == null || plan.isDegraded()) {
            vo.setAnswer(scopePrefix(actualScope) + ANSWER_GUIDANCE);
            return vo;
        }

        String requested = normalizeRequested(plan.getRequestedScope());
        if (requested == null) {
            vo.setAnswer(scopePrefix(actualScope) + ANSWER_GUIDANCE);
            return vo;
        }
        vo.setRequestedScope(requested);
        if (plan.getMetric() != null && !plan.getMetric().isBlank()) {
            return queryAttendanceStats(vo, employeeId, actualScope, requested, deptName, plan, plan.getMetric());
        }
        AiActQueryPlanResponse.Query query = plan.getQuery();
        String entity = query == null || query.getEntity() == null ? null : query.getEntity().trim();
        if (entity == null || !ENTITY_LABELS.containsKey(entity)) {
            vo.setAnswer(scopePrefix(actualScope) + ANSWER_GUIDANCE);
            return vo;
        }
        vo.setEntity(entity);
        vo.setEntityLabel(ENTITY_LABELS.get(entity));

        String targetDept = plan.getTargetDepartmentName();
        if (targetDept != null && !targetDept.isBlank()
                && (deptName == null || !targetDept.trim().equals(deptName))) {
            vo.setRefused(true);
            vo.setAnswer(scopePrefix(actualScope) + "暂不支持按部门名称查询其他部门的数据。");
            return vo;
        }

        if (!withinScope(actualScope, requested)) {
            vo.setRefused(true);
            vo.setAnswer(scopePrefix(actualScope) + "无法查询" + requestedLabel(requested) + "数据。");
            return vo;
        }

        String effective = effectiveScope(requested, actualScope);
        Set<String> allowedIds = null;
        boolean restrict = !COMPANY.equals(effective);
        if (SELF.equals(effective)) {
            allowedIds = Set.of(employeeId);
        } else if (DEPARTMENT.equals(effective)) {
            allowedIds = dataScopeService.visibleEmployeeIds(employeeId, 2);
        }
        if (restrict && (allowedIds == null || allowedIds.isEmpty())) {
            fillResultScope(vo, effective);
            vo.setAnswer(answer(actualScope, effective, entity, List.of(), false));
            return vo;
        }

        SemanticQueryRequest semantic = new SemanticQueryRequest();
        semantic.setEntity(entity);
        semantic.setTraverse(List.of());
        List<SemanticQueryRequest.Filter> filters = new ArrayList<>();
        if (restrict) {
            String scopeColumn = "employee".equals(entity) ? "id" : "employee_id";
            filters.add(filter(scopeColumn, "in", new ArrayList<>(new LinkedHashSet<>(allowedIds))));
        }
        if (query.getFilters() != null) {
            for (AiActQueryPlanResponse.Filter modelFilter : query.getFilters()) {
                SemanticQueryRequest.Filter safe = safeFilter(entity, modelFilter);
                if (safe != null) {
                    filters.add(safe);
                }
            }
        }
        semantic.setFilters(filters);

        SemanticQueryResultVO result;
        try {
            result = semanticQueryService.query(semantic);
        } catch (SemanticRequestException e) {
            log.info("助手员工查询条件被语义层拒绝: {}", e.getMessage());
            vo.setAnswer(scopePrefix(actualScope) + "暂时无法执行这个员工查询条件，请换一种说法。");
            return vo;
        }
        List<Map<String, Object>> rows = result == null || result.getData() == null
                ? List.of() : result.getData();
        vo.setRowCount(rows.size());
        vo.setTruncated(result != null && result.isTruncated());
        fillResultScope(vo, effective);
        vo.setAnswer(answer(actualScope, effective, entity, rows, vo.isTruncated()));
        return vo;
    }

    private AssistantDataQueryVO queryAttendanceStats(AssistantDataQueryVO vo, String employeeId,
                                                      int actualScope, String requested, String deptName,
                                                      AiActQueryPlanResponse plan, String rawMetric) {
        String metric = normalizeMetric(rawMetric);
        if (metric == null) {
            vo.setAnswer(scopePrefix(actualScope) + ANSWER_GUIDANCE);
            return vo;
        }
        vo.setMetric(metric);
        vo.setEntity(ATTENDANCE_STATS);
        vo.setEntityLabel(ATTENDANCE_STATS_LABEL);

        String targetDept = plan.getTargetDepartmentName();
        if (targetDept != null && !targetDept.isBlank()
                && (deptName == null || !targetDept.trim().equals(deptName))) {
            vo.setRefused(true);
            vo.setAnswer(scopePrefix(actualScope) + "暂不支持按部门名称查询其他部门的数据。");
            return vo;
        }
        if (!withinScope(actualScope, requested)) {
            vo.setRefused(true);
            vo.setAnswer(scopePrefix(actualScope) + "无法查询" + requestedLabel(requested) + "数据。");
            return vo;
        }

        String effective = effectiveScope(requested, actualScope);
        Set<String> allowedIds = null;
        if (SELF.equals(effective)) {
            allowedIds = Set.of(employeeId);
        } else if (DEPARTMENT.equals(effective)) {
            allowedIds = dataScopeService.visibleEmployeeIds(employeeId, 2);
        }
        if (AssistantAttendanceStatsService.METRIC_ATTENDANCE_RATE.equals(metric)
                && COMPANY.equals(effective)) {
            List<String> allVisible = dataScopeService.visibleEmployeeList(employeeId, 3);
            allowedIds = allVisible == null ? new LinkedHashSet<>() : new LinkedHashSet<>(allVisible);
        }

        Optional<AssistantAttendanceStatsService.StatsResult> outcome;
        try {
            outcome = attendanceStatsService.calculate(metric, plan.getDateFrom(), plan.getDateTo(), allowedIds);
        } catch (Exception e) {
            log.warn("考勤统计执行失败，不返回数字: {}", e.getMessage());
            outcome = Optional.empty();
        }
        if (outcome.isEmpty()) {
            vo.setMetric(null);
            vo.setEntity(null);
            vo.setEntityLabel(null);
            vo.setDateFrom(null);
            vo.setDateTo(null);
            vo.setAnswer(scopePrefix(actualScope) + ANSWER_GUIDANCE);
            return vo;
        }
        AssistantAttendanceStatsService.StatsResult stats = outcome.get();
        vo.setMetric(stats.metric());
        vo.setDateFrom(stats.dateFrom());
        vo.setDateTo(stats.dateTo());
        fillResultScope(vo, effective);
        vo.setAnswer(resultPrefix(actualScope, effective) + stats.answerTail());
        return vo;
    }

    private String currentDepartmentName(String employeeId) {
        try {
            Result<EmployeeInternalDTO> result = employeeFeignClient.getById(employeeId);
            EmployeeInternalDTO employee = result == null ? null : result.getData();
            return employee == null ? null : employee.getDepartmentName();
        } catch (Exception e) {
            log.warn("查询当前员工部门名失败，按无部门名继续: {}", e.getMessage());
            return null;
        }
    }

    private static AssistantDataQueryVO base(int actualScope) {
        AssistantDataQueryVO vo = new AssistantDataQueryVO();
        vo.setRefused(false);
        vo.setRequestedScope(UNSPECIFIED);
        vo.setScope(actualScope);
        vo.setScopeLabel(scopeLabel(actualScope));
        vo.setAnswer("");
        vo.setRowCount(0);
        vo.setTruncated(false);
        return vo;
    }

    private static int actualScope() {
        int scope = UserContext.getScope();
        return scope >= 1 && scope <= 3 ? scope : 1;
    }

    private static String scopeLabel(int scope) {
        return switch (scope) {
            case 2 -> "本部门及子部门";
            case 3 -> "全公司";
            default -> "本人";
        };
    }

    private static String requestedLabel(String requested) {
        return switch (requested) {
            case SELF -> "本人";
            case DEPARTMENT -> "本部门及子部门";
            case COMPANY -> "全公司";
            default -> "";
        };
    }

    private static String scopePrefix(int scope) {
        return "你当前的数据范围是“" + scopeLabel(scope) + "”，";
    }

    private static void fillResultScope(AssistantDataQueryVO vo, String effective) {
        vo.setResultScope(effective);
        vo.setResultScopeLabel(requestedLabel(effective));
    }

    private static String resultPrefix(int actualScope, String resultScope) {
        return "本次查询范围：" + requestedLabel(resultScope)
                + "；你的数据权限：" + scopeLabel(actualScope) + "；";
    }

    /** 只接受两个受控统计指标；不认识的输出返回 null，调用方按无法理解处理。 */
    static String normalizeMetric(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.trim().toLowerCase();
        if (AssistantAttendanceStatsService.METRIC_ATTENDANCE_RATE.equals(value)
                || AssistantAttendanceStatsService.METRIC_LATE_COUNT.equals(value)) {
            return value;
        }
        return null;
    }

    /** 归一化模型输出；null/空白/unspecified 视作未指定，不认识的取值返回 null（按无法理解处理）。 */
    static String normalizeRequested(String raw) {
        if (raw == null || raw.isBlank()) {
            return UNSPECIFIED;
        }
        String value = raw.trim().toLowerCase();
        return switch (value) {
            case SELF, DEPARTMENT, COMPANY, UNSPECIFIED -> value;
            default -> null;
        };
    }

    static boolean withinScope(int actualScope, String requested) {
        return switch (requested) {
            case SELF -> true;
            case DEPARTMENT -> actualScope >= 2;
            case COMPANY -> actualScope == 3;
            case UNSPECIFIED -> true;
            default -> false;
        };
    }

    /** 未指定范围时：scope1 用本人，scope2 用本部门树，scope3 用全公司。 */
    static String effectiveScope(String requested, int actualScope) {
        if (SELF.equals(requested) || DEPARTMENT.equals(requested) || COMPANY.equals(requested)) {
            return requested;
        }
        return switch (actualScope) {
            case 2 -> DEPARTMENT;
            case 3 -> COMPANY;
            default -> SELF;
        };
    }

    private static SemanticQueryRequest.Filter filter(String field, String op, Object value) {
        SemanticQueryRequest.Filter filter = new SemanticQueryRequest.Filter();
        filter.setField(field);
        filter.setOp(op);
        filter.setValue(value);
        return filter;
    }

    /**
     * 模型给的过滤条件只复制安全部分：id/department_id/employee_id 与该实体其他非白名单字段直接丢弃，
     * 运算符/值不合法也丢弃。前端或模型都不能通过 filter 改变服务端算出的范围。
     */
    private static SemanticQueryRequest.Filter safeFilter(String entity, AiActQueryPlanResponse.Filter source) {
        if (source == null || source.getField() == null) {
            return null;
        }
        String field = source.getField().trim();
        Set<String> allowed = ALLOWED_FIELDS.get(entity);
        if (allowed == null || IDENTITY_FIELDS.contains(field) || !allowed.contains(field)) {
            return null;
        }
        String op = source.getOp() == null || source.getOp().isBlank()
                ? "eq" : source.getOp().trim().toLowerCase();
        if (!ALLOWED_OPS.contains(op)) {
            return null;
        }
        Object value = source.getValue();
        if (value == null || value instanceof Map<?, ?> || value instanceof Collection<?>) {
            if (!("in".equals(op) || "not_in".equals(op)) || !(value instanceof Collection<?> values)
                    || values.isEmpty()) {
                return null;
            }
            return filter(field, op, new ArrayList<>(values));
        }
        return filter(field, op, value);
    }

    private static String answer(int actualScope, String resultScope, String entity,
                                 List<Map<String, Object>> rows, boolean truncated) {
        StringBuilder sb = new StringBuilder(resultPrefix(actualScope, resultScope));
        switch (entity) {
            case ATTENDANCE_RECORD -> appendAttendance(sb, rows);
            case LEAVE_REQUEST -> appendLeaveRequest(sb, rows);
            case LEAVE_BALANCE -> appendLeaveBalance(sb, rows);
            default -> appendEmployee(sb, rows);
        }
        if (truncated) {
            sb.append("结果超过 200 条，已截断。");
        }
        return sb.toString();
    }

    private static void appendEmployee(StringBuilder sb, List<Map<String, Object>> rows) {
        sb.append("共查到 ").append(rows.size()).append(" 名员工");
        if (rows.isEmpty()) {
            sb.append("，在当前范围内没有查到员工。");
            return;
        }
        sb.append("：");
        int shown = Math.min(10, rows.size());
        for (int i = 0; i < shown; i++) {
            if (i > 0) {
                sb.append('、');
            }
            Map<String, Object> row = rows.get(i);
            Object name = rowValue(row, "employee.real_name");
            Object no = rowValue(row, "employee.employee_no");
            sb.append(name == null ? "（未知）" : name)
                    .append('（').append(no == null ? "—" : no).append('）');
        }
        appendMore(sb, rows.size(), "名");
        sb.append('。');
    }

    private static void appendAttendance(StringBuilder sb, List<Map<String, Object>> rows) {
        sb.append("共查到 ").append(rows.size()).append(" 条考勤记录");
        if (rows.isEmpty()) {
            sb.append("，在当前范围内没有查到考勤记录。");
            return;
        }
        sb.append("：");
        int shown = Math.min(10, rows.size());
        for (int i = 0; i < shown; i++) {
            if (i > 0) {
                sb.append('；');
            }
            Map<String, Object> row = rows.get(i);
            sb.append(textValue(row, "attendance_record.check_in_date", "—"))
                    .append(' ').append(textValue(row, "attendance_record.time_label", "—"))
                    .append(' ').append(textValue(row, "attendance_record.check_in_type_label", "—"))
                    .append('（').append(textValue(row, "attendance_record.real_name", "未知")).append('）');
        }
        appendMore(sb, rows.size(), "条");
        sb.append('。');
    }

    private static void appendLeaveRequest(StringBuilder sb, List<Map<String, Object>> rows) {
        sb.append("共查到 ").append(rows.size()).append(" 条请假记录，合计 ")
                .append(decimalText(sumDecimal(rows, "leave_request.duration_days"))).append(" 天");
        if (rows.isEmpty()) {
            sb.append("，在当前范围内没有查到请假记录。");
            return;
        }
        sb.append("：");
        int shown = Math.min(10, rows.size());
        for (int i = 0; i < shown; i++) {
            if (i > 0) {
                sb.append('；');
            }
            Map<String, Object> row = rows.get(i);
            sb.append(textValue(row, "leave_request.real_name", "未知")).append(' ')
                    .append(textValue(row, "leave_request.start_date", "—")).append('~')
                    .append(textValue(row, "leave_request.end_date", "—")).append(' ')
                    .append(textValue(row, "leave_request.leave_type_label", "—")).append(' ')
                    .append(decimalText(rowValue(row, "leave_request.duration_days"))).append(" 天（")
                    .append(textValue(row, "leave_request.status_label", "—")).append('）');
        }
        appendMore(sb, rows.size(), "条");
        sb.append('。');
    }

    private static void appendLeaveBalance(StringBuilder sb, List<Map<String, Object>> rows) {
        sb.append("共查到 ").append(rows.size()).append(" 条假期额度");
        if (rows.isEmpty()) {
            sb.append("，在当前范围内没有查到假期额度。");
            return;
        }
        sb.append("：");
        int shown = Math.min(10, rows.size());
        for (int i = 0; i < shown; i++) {
            if (i > 0) {
                sb.append('；');
            }
            Map<String, Object> row = rows.get(i);
            sb.append(textValue(row, "leave_balance.real_name", "未知")).append(' ')
                    .append(textValue(row, "leave_balance.year", "—")).append(" 年 ")
                    .append(textValue(row, "leave_balance.leave_type_label", "—")).append("：总额 ")
                    .append(decimalText(rowValue(row, "leave_balance.total_days"))).append(" 天、已用 ")
                    .append(decimalText(rowValue(row, "leave_balance.used_days"))).append(" 天、剩余 ")
                    .append(decimalText(rowValue(row, "leave_balance.remaining_days"))).append(" 天");
        }
        appendMore(sb, rows.size(), "条");
        sb.append('。');
    }

    private static void appendMore(StringBuilder sb, int total, String unit) {
        if (total > 10) {
            sb.append(" 等，仅列出前 10 ").append(unit);
        }
    }

    private static Object rowValue(Map<String, Object> row, String key) {
        return row == null ? null : row.get(key);
    }

    private static String textValue(Map<String, Object> row, String key, String fallback) {
        Object value = rowValue(row, key);
        if (value == null) {
            return fallback;
        }
        String text = String.valueOf(value);
        return text.isBlank() ? fallback : text;
    }

    private static String decimalText(Object value) {
        if (value == null) {
            return "—";
        }
        try {
            BigDecimal decimal = value instanceof BigDecimal exact
                    ? exact : new BigDecimal(String.valueOf(value));
            decimal = decimal.stripTrailingZeros();
            return decimal.scale() <= 0 ? decimal.toBigInteger().toString() : decimal.toPlainString();
        } catch (NumberFormatException e) {
            return String.valueOf(value);
        }
    }

    private static BigDecimal sumDecimal(List<Map<String, Object>> rows, String key) {
        BigDecimal total = BigDecimal.ZERO;
        for (Map<String, Object> row : rows) {
            Object value = rowValue(row, key);
            if (value == null) {
                continue;
            }
            try {
                total = total.add(value instanceof BigDecimal exact
                        ? exact : new BigDecimal(String.valueOf(value)));
            } catch (NumberFormatException ignored) {
                // 语义层返回的数值列应可解析；个别坏值不参与合计，更不能让模型文字冒充数字。
            }
        }
        return total;
    }
}
