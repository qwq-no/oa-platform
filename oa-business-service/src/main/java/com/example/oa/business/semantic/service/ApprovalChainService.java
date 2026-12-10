package com.example.oa.business.semantic.service;

import com.example.oa.business.feign.EmployeeFeignClient;
import com.example.oa.business.semantic.dto.ApprovalChainRequest;
import com.example.oa.business.semantic.entity.SemanticRule;
import com.example.oa.business.semantic.support.Json;
import com.example.oa.business.semantic.support.RuleEvaluator;
import com.example.oa.business.semantic.support.RuleText;
import com.example.oa.business.semantic.support.SemanticRequestException;
import com.example.oa.business.semantic.vo.ApprovalChainVO;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.result.Result;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 审批链解析（B59 / {@code D-24}）。
 * <p>
 * 分工：<b>规则算各级"要谁"</b>（{@link RuleEvaluator}，含 {@code D-23} 的冲突/例外语义），
 * <b>resolver 算"这个人是谁"</b>（四类：部门负责人、上级部门负责人、角色、岗位）。
 * 这里没有任何一条业务 if——加请假规则只改 {@code semantic_rule} 的数据。
 * <p>
 * 候选池语义（{@code D-24}）：多人 → 返回全部，{@code mode=any}（或签）；同一人跨级出现只留第一次；
 * 候选人是申请人本人 → 剔除（不能自己批自己）。剔除/去重后为空 → 该级跳过并记 {@code incomplete}。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ApprovalChainService {

    /** 规则里沿用的短名与 {@code sys_role.code} 不一致时的别名（历史数据 `gm`）。 */
    private static final Map<String, String> ROLE_ALIAS = Map.of("gm", "general_manager");

    private static final String DEPT_MANAGER = "dept_manager";
    private static final String PARENT_DEPT_MANAGER = "parent_dept_manager";
    private static final String ROLE_PREFIX = "role:";
    private static final String POSITION_PREFIX = "position:";

    private final SemanticRuleService ruleService;
    private final PeopleDirectory directory;
    private final EmployeeFeignClient employeeFeignClient;

    public ApprovalChainVO resolve(ApprovalChainRequest request) {
        if (request == null || request.getEmployeeNo() == null || request.getEmployeeNo().isBlank()) {
            throw new SemanticRequestException("缺少 employeeNo（申请人工号）");
        }
        if (request.getDays() == null) {
            throw new SemanticRequestException("缺少 days（请假天数）");
        }
        PeopleDirectory.Employee applicant = employee(request.getEmployeeNo().trim());
        if (applicant == null) {
            throw new SemanticRequestException("员工不存在：" + request.getEmployeeNo());
        }
        PeopleDirectory.Department dept = directory.department(applicant.departmentId());
        int days = request.getDays();

        Map<String, SemanticRule> byKey = new LinkedHashMap<>();
        ruleService.enabledRules().forEach(rule -> byKey.put(rule.getRuleKey(), rule));

        Map<String, Object> vars = new LinkedHashMap<>();
        vars.put("duration_days", days);
        vars.put("applicant_id", applicant.id());
        vars.put("applicant_is_dept_manager", dept != null && applicant.id().equals(dept.managerId()));
        vars.put("department_id", applicant.departmentId());
        if (request.getLeaveType() != null && !request.getLeaveType().isBlank()) {
            vars.put("leave_type", request.getLeaveType().trim());
        }
        if (request.getStartDate() != null && !request.getStartDate().isBlank()) {
            vars.put("start_date", request.getStartDate().trim());
        }

        RuleEvaluator.Evaluation evaluation = RuleEvaluator.evaluate(
                new ArrayList<>(byKey.values()), vars, LocalDate.now(), null);

        // 约束命中的含义是"这单不该提"，不是"服务端错误"：HTTP 200 + code=0 + 规则原话
        for (RuleEvaluator.Hit hit : evaluation.hits()) {
            if (hit.matched() && "constraint".equals(hit.kind())) {
                throw new BusinessException(hit.conclusion());
            }
        }

        ApprovalChainVO vo = new ApprovalChainVO();
        vo.setRules(evaluation.hits().stream().map(ApprovalChainService::ruleVO).toList());
        vo.setSuppressed(evaluation.suppressed().stream().map(s -> {
            ApprovalChainVO.Suppressed suppressed = new ApprovalChainVO.Suppressed();
            suppressed.setKey(s.key());
            suppressed.setBy(s.by());
            suppressed.setReason(s.reason());
            return suppressed;
        }).toList());

        RuleEvaluator.Hit winner = evaluation.hits().stream()
                .filter(h -> h.matched() && "exception".equals(h.kind()))
                .findFirst()
                .orElse(evaluation.strictest());
        if (winner == null) {
            vo.setIncomplete(true);
            vo.setWarnings(List.of("没有匹配到任何审批规则，无法给出审批链"));
            vo.setExplain(applicant.employeeNo() + "（" + deptName(dept) + "）未能匹配审批规则");
            log.info("审批链: employeeNo={}, days={}, 无匹配规则", applicant.employeeNo(), days);
            return vo;
        }

        SemanticRule winnerRule = byKey.get(winner.key());
        List<ApprovalChainVO.Step> steps = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        Set<String> seenNos = new HashSet<>();
        Map<String, String> deptNames = new HashMap<>();
        boolean incomplete = false;

        List<Token> tokens = tokens(winnerRule, winner);
        for (int i = 0; i < tokens.size(); i++) {
            Token token = tokens.get(i);
            String label = label(token.approver());
            List<PeopleDirectory.Employee> pool = resolve(token.approver(), applicant, dept, deptNames, warnings);
            List<PeopleDirectory.Employee> candidates = new ArrayList<>();
            boolean single = isStructural(token.approver());
            boolean covered = false;
            boolean selfExcluded = false;
            for (PeopleDirectory.Employee person : pool) {
                if (applicant.employeeNo() != null && applicant.employeeNo().equals(person.employeeNo())) {
                    covered = true;
                    selfExcluded = true;
                    warnings.add("第 " + (i + 1) + " 级「" + label + "」的候选人 " + display(person)
                            + " 就是申请人本人，已剔除");
                    continue;
                }
                if (person.employeeNo() != null && seenNos.contains(person.employeeNo())) {
                    covered = true;
                    warnings.add("第 " + (i + 1) + " 级「" + label + "」的候选人 " + display(person)
                            + " 已在前面的级别出现，已去重");
                    continue;
                }
                candidates.add(person);
                // 结构级（部门负责人/上级部门负责人）一级只要一个人：
                // 更远的祖先只是"最近那位被剔除时"的兜底，不能当成同级的候选池
                if (single) {
                    break;
                }
            }
            candidates.forEach(person -> {
                if (person.employeeNo() != null) {
                    seenNos.add(person.employeeNo());
                }
            });
            if (candidates.isEmpty()) {
                // 纯去重（该级已被前面那一级覆盖）不算缺人；候选人被剔除后无人可用才算链不完整
                if (!covered || selfExcluded) {
                    incomplete = true;
                    warnings.add("第 " + (i + 1) + " 级「" + label + "」无可用审批人，该级跳过");
                }
                continue;
            }
            ApprovalChainVO.Step step = new ApprovalChainVO.Step();
            step.setLevel(steps.size() + 1);
            step.setApprover(token.approver());
            step.setLabel(label);
            step.setMode(token.mode());
            step.setSource(winner.key());
            for (PeopleDirectory.Employee person : candidates) {
                ApprovalChainVO.Candidate candidate = new ApprovalChainVO.Candidate();
                candidate.setEmployeeNo(person.employeeNo());
                candidate.setRealName(person.realName());
                candidate.setDeptName(deptNames.computeIfAbsent(
                        String.valueOf(person.departmentId()), id -> deptName(directory.department(id))));
                step.getCandidates().add(candidate);
            }
            steps.add(step);
        }

        vo.setSteps(steps);
        vo.setIncomplete(incomplete);
        vo.setWarnings(warnings);
        vo.setExplain(explain(applicant, dept, steps, winnerRule, winner, incomplete));
        log.info("审批链: employeeNo={}, days={}, rule={}, kind={}, levels={}, incomplete={}, warnings={}",
                applicant.employeeNo(), days, winner.key(), winner.kind(), steps.size(), incomplete,
                warnings.size());
        return vo;
    }

    // ---------------------------------------------------------------- resolver

    /** 四类 resolver，返回<b>有序</b>候选池（上级链可能有多级，便于剔除申请人后向下兜底）。 */
    private List<PeopleDirectory.Employee> resolve(String approver, PeopleDirectory.Employee applicant,
                                                   PeopleDirectory.Department dept,
                                                   Map<String, String> deptNames, List<String> warnings) {
        if (DEPT_MANAGER.equals(approver)) {
            return deptManager(dept, warnings);
        }
        if (PARENT_DEPT_MANAGER.equals(approver)) {
            return parentManagers(dept, warnings);
        }
        if (approver.startsWith(ROLE_PREFIX)) {
            return roleMembers(approver.substring(ROLE_PREFIX.length()), warnings);
        }
        if (approver.startsWith(POSITION_PREFIX)) {
            return positionMembers(approver.substring(POSITION_PREFIX.length()), warnings);
        }
        // 无前缀：历史规则里直接写角色 code（hr_director / gm）
        return roleMembers(ROLE_ALIAS.getOrDefault(approver, approver), warnings);
    }

    private List<PeopleDirectory.Employee> deptManager(PeopleDirectory.Department dept, List<String> warnings) {
        if (dept == null) {
            warnings.add("申请人没有归属部门，无法解析部门负责人");
            return List.of();
        }
        if (dept.managerId() == null || dept.managerId().isBlank()) {
            warnings.add("部门「" + dept.name() + "」未配置负责人");
            return List.of();
        }
        PeopleDirectory.Employee manager = directory.byId(dept.managerId());
        if (manager == null || !active(manager)) {
            warnings.add("部门「" + dept.name() + "」的负责人不在职或不存在");
            return List.of();
        }
        return List.of(manager);
    }

    /** 沿 {@code parent_id} 向上，收集所有"有负责人"的祖先（近 → 远）。 */
    private List<PeopleDirectory.Employee> parentManagers(PeopleDirectory.Department dept,
                                                         List<String> warnings) {
        if (dept == null) {
            warnings.add("申请人没有归属部门，无法解析上级部门负责人");
            return List.of();
        }
        List<PeopleDirectory.Employee> out = new ArrayList<>();
        Set<String> visited = new LinkedHashSet<>();
        visited.add(dept.id());
        String parentId = dept.parentId();
        while (parentId != null && !parentId.isBlank() && visited.add(parentId)) {
            PeopleDirectory.Department parent = directory.department(parentId);
            if (parent == null) {
                break;
            }
            if (parent.managerId() != null && !parent.managerId().isBlank()) {
                PeopleDirectory.Employee manager = directory.byId(parent.managerId());
                if (manager != null && active(manager)) {
                    out.add(manager);
                }
            }
            parentId = parent.parentId();
        }
        if (out.isEmpty()) {
            warnings.add("部门「" + dept.name() + "」之上没有配置负责人的上级部门");
        }
        return out;
    }

    private List<PeopleDirectory.Employee> roleMembers(String roleCode, List<String> warnings) {
        if (roleCode == null || roleCode.isBlank()) {
            warnings.add("角色 code 为空，无法解析审批人");
            return List.of();
        }
        List<String> userIds;
        try {
            Result<List<String>> response = employeeFeignClient.getRoleUserIds(roleCode);
            userIds = response == null ? null : response.getData();
        } catch (Exception e) {
            warnings.add("查询角色「" + roleCode + "」成员失败：" + e.getMessage());
            return List.of();
        }
        if (userIds == null || userIds.isEmpty()) {
            warnings.add("角色「" + roleCode + "」未配置审批人");
            return List.of();
        }
        List<PeopleDirectory.Employee> members = directory.byUserIds(userIds).stream()
                .filter(ApprovalChainService::active)
                .sorted((a, b) -> nullSafe(a.employeeNo()).compareTo(nullSafe(b.employeeNo())))
                .toList();
        if (members.isEmpty()) {
            warnings.add("角色「" + roleCode + "」没有在职成员");
        }
        return members;
    }

    private List<PeopleDirectory.Employee> positionMembers(String position, List<String> warnings) {
        List<PeopleDirectory.Employee> members = directory.byPosition(position).stream()
                .filter(ApprovalChainService::active)
                .sorted((a, b) -> nullSafe(a.employeeNo()).compareTo(nullSafe(b.employeeNo())))
                .toList();
        if (members.isEmpty()) {
            warnings.add("岗位「" + position + "」没有在职成员");
        }
        return members;
    }

    // ---------------------------------------------------------------- 规则求值

    /** {@code require[]} 既兼容字符串，也兼容 {@code {approver,mode}} 对象（本批先按字符串用）。 */
    private List<Token> tokens(SemanticRule rule, RuleEvaluator.Hit hit) {
        List<Token> tokens = new ArrayList<>();
        Map<String, Object> then = rule == null ? Map.of() : Json.read(rule.getThenJson(), Map.class);
        Object require = then == null ? null : then.get("require");
        if (require instanceof Collection<?> list && !list.isEmpty()) {
            for (Object entry : list) {
                if (entry instanceof Map<?, ?> map) {
                    Object approver = map.get("approver");
                    if (approver == null || String.valueOf(approver).isBlank()) {
                        continue;
                    }
                    Object mode = map.get("mode");
                    tokens.add(new Token(String.valueOf(approver).trim(),
                            mode == null || String.valueOf(mode).isBlank() ? "any" : String.valueOf(mode)));
                } else if (entry != null && !String.valueOf(entry).isBlank()) {
                    tokens.add(new Token(String.valueOf(entry).trim(), "any"));
                }
            }
        }
        if (tokens.isEmpty()) {
            for (String text : hit.require()) {
                if (text != null && !text.isBlank()) {
                    tokens.add(new Token(text.trim(), "any"));
                }
            }
        }
        return tokens;
    }

    private static ApprovalChainVO.Rule ruleVO(RuleEvaluator.Hit hit) {
        ApprovalChainVO.Rule rule = new ApprovalChainVO.Rule();
        rule.setKey(hit.key());
        rule.setLabel(hit.label());
        rule.setKind(hit.kind());
        rule.setMatched(hit.matched());
        rule.setConclusion(hit.conclusion());
        return rule;
    }

    // ---------------------------------------------------------------- 文案

    private String explain(PeopleDirectory.Employee applicant, PeopleDirectory.Department dept,
                           List<ApprovalChainVO.Step> steps, SemanticRule rule,
                           RuleEvaluator.Hit hit, boolean incomplete) {
        StringBuilder sb = new StringBuilder();
        sb.append(applicant.employeeNo()).append("（").append(deptName(dept)).append("）");
        for (ApprovalChainVO.Step step : steps) {
            sb.append(" → ").append(step.getLabel()).append(' ');
            for (int i = 0; i < step.getCandidates().size(); i++) {
                if (i > 0) {
                    sb.append('、');
                }
                ApprovalChainVO.Candidate candidate = step.getCandidates().get(i);
                sb.append(candidate.getRealName());
                if (candidate.getDeptName() != null) {
                    sb.append("（").append(candidate.getDeptName()).append("）");
                }
            }
        }
        if (steps.isEmpty()) {
            sb.append(" → 无可用审批人");
        }
        sb.append("；依据「").append(basisOf(rule, hit)).append("」");
        if (incomplete) {
            sb.append("；注意：审批链不完整");
        }
        return sb.toString();
    }

    /** 优先用规则的 {@code then.reason}（"请假超过 3 天需上级审批"），退回 conclusion / label。 */
    private static String basisOf(SemanticRule rule, RuleEvaluator.Hit hit) {
        Map<String, Object> then = rule == null ? null : Json.read(rule.getThenJson(), Map.class);
        if (then != null) {
            Object reason = then.get("reason");
            if (reason != null && !String.valueOf(reason).isBlank()) {
                return String.valueOf(reason);
            }
        }
        if (hit.conclusion() != null && !hit.conclusion().isBlank()) {
            return hit.conclusion();
        }
        return hit.label() == null ? hit.key() : hit.label();
    }

    /** 结构级 resolver：一级只出一个人（角色/岗位才是候选池）。 */
    private static boolean isStructural(String approver) {
        return DEPT_MANAGER.equals(approver) || PARENT_DEPT_MANAGER.equals(approver);
    }

    private static String label(String approver) {        if (approver.startsWith(ROLE_PREFIX)) {
            String code = approver.substring(ROLE_PREFIX.length());
            String label = RuleText.approverLabel(code);
            return label.equals(code) ? "角色:" + code : label;
        }
        if (approver.startsWith(POSITION_PREFIX)) {
            return "岗位:" + approver.substring(POSITION_PREFIX.length());
        }
        return RuleText.approverLabel(approver);
    }

    private static String display(PeopleDirectory.Employee person) {
        return person.realName() == null ? nullSafe(person.employeeNo()) : person.realName();
    }

    private static String deptName(PeopleDirectory.Department dept) {
        return dept == null || dept.name() == null ? "无部门" : dept.name();
    }

    private static boolean active(PeopleDirectory.Employee employee) {
        return employee.status() == null || employee.status() == 1;
    }

    private static String nullSafe(String value) {
        return value == null ? "" : value;
    }

    private PeopleDirectory.Employee employee(String employeeNoOrId) {
        PeopleDirectory.Employee byNo = directory.byNo(employeeNoOrId);
        return byNo != null ? byNo : directory.byId(employeeNoOrId);
    }

    private record Token(String approver, String mode) {
    }
}
