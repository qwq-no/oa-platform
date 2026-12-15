package com.example.oa.business.kb.service;

import com.example.oa.business.context.UserContext;
import com.example.oa.business.semantic.dto.ApprovalChainRequest;
import com.example.oa.business.semantic.service.ApprovalChainService;
import com.example.oa.business.semantic.service.PeopleDirectory;
import com.example.oa.business.semantic.vo.ApprovalChainVO;
import com.example.oa.business.support.DataScopeService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 实例型答案（B59）：把审批链写成一段话。
 * <p>
 * 人名<b>只能来自</b> {@link ApprovalChainService} 的候选池——这里不拼任何没在
 * {@code candidates} 里出现过的人，问题里提到的人名不会因为"看起来像"就写进答案。
 * <p>
 * 申请人的定位顺序：问题里给的工号 → 问题里点名的部门（取该部门一位在职员工为代表）→
 * 当前登录人。天数没给时按 1 天算，并在答案里写明这个假设。
 * <p>
 * 权限（B103）：能不能看某个员工的数据由当前用户的<b>数据范围</b>（scope）决定，
 * 与 {@code semantic:read} 无关。超出范围时<b>不调</b> {@link ApprovalChainService}，
 * 只回一句无权说明（不给审批链、不给 dataPath、不出现他人姓名/工号）。
 * 本人永远可看；mixed 场景只影响实例那半段，制度那半段照常答。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InstanceAnswerService {

    /** 没说天数时的假设值：1 天，链最短，不会凭空多出审批级 */
    static final int DEFAULT_DAYS = 1;

    private final ApprovalChainService chainService;
    private final PeopleDirectory directory;
    private final DataScopeService dataScopeService;

    public record Instance(String answer, String explain, String dataPath, ApprovalChainVO chain) {
    }

    public Instance answer(String question, KbIntentService.Decision decision) {
        PeopleDirectory.Employee applicant = applicant(decision);
        if (applicant == null) {
            return new Instance("没有找到问题里指向的员工，暂时无法给出审批链。", null, null, null);
        }
        // B103：定位到员工后先按当前用户的数据范围校验；超范围直接回无权说明，不碰审批链
        String viewerEmployeeId = UserContext.getEmployeeId();
        int scope = UserContext.getScope();
        if (!dataScopeService.canView(viewerEmployeeId, scope, applicant.id())) {
            log.info("实例答案被数据范围拦截: viewer={}, scope={}, target={}", viewerEmployeeId, scope,
                    applicant.employeeNo());
            return new Instance(noPermissionMessage(scope), null, null, null);
        }
        int days = decision.days() == null ? DEFAULT_DAYS : decision.days();
        boolean assumedDays = decision.days() == null;

        ApprovalChainRequest request = new ApprovalChainRequest();
        request.setEmployeeNo(applicant.employeeNo());
        request.setDays(days);
        request.setLeaveType(decision.leaveType());
        try {
            ApprovalChainVO chain = chainService.resolve(request);
            return new Instance(paragraph(applicant, days, assumedDays, chain), chain.getExplain(),
                    dataPath(applicant, days), chain);
        } catch (Exception e) {
            // 业务拒绝（如天数必须大于 0）与解析失败都不该 500：给一句能读懂的说明
            log.info("实例答案生成失败: employeeNo={}, days={}, 原因={}",
                    applicant.employeeNo(), days, e.getMessage());
            return new Instance("按当前规则无法给出审批链：" + e.getMessage(), null, null, null);
        }
    }

    // ---------------------------------------------------------------- 定位申请人

    PeopleDirectory.Employee applicant(KbIntentService.Decision decision) {
        if (decision.employeeNo() != null && !decision.employeeNo().isBlank()) {
            PeopleDirectory.Employee byNo = directory.byNo(decision.employeeNo());
            if (byNo != null) {
                return byNo;
            }
            PeopleDirectory.Employee byId = directory.byId(decision.employeeNo());
            if (byId != null) {
                return byId;
            }
            log.warn("问题里的工号不存在，改按部门/当前用户定位: {}", decision.employeeNo());
        }
        if (decision.deptName() != null && !decision.deptName().isBlank()) {
            PeopleDirectory.Department dept = directory.departmentByName(decision.deptName());
            if (dept != null) {
                PeopleDirectory.Employee representative = representative(dept);
                if (representative != null) {
                    return representative;
                }
            }
        }
        String employeeId = UserContext.getEmployeeId();
        return employeeId == null ? null : directory.byId(employeeId);
    }

    /** 部门里挑一位代表：优先普通员工（不是负责人），按工号取第一个，保证结果确定。 */
    private PeopleDirectory.Employee representative(PeopleDirectory.Department dept) {
        List<PeopleDirectory.Employee> members = directory.byDepartment(dept.id());
        if (members.isEmpty()) {
            return null;
        }
        for (PeopleDirectory.Employee member : members) {
            if (member.id() == null || !member.id().equals(dept.managerId())) {
                return member;
            }
        }
        return members.get(0);
    }

    // ---------------------------------------------------------------- 文案

    /** 无权说明：只说可查看范围，不出现目标员工的姓名/工号（部门代表也不泄露）。 */
    private static String noPermissionMessage(int scope) {
        String label = switch (scope) {
            case 2 -> "本部门";
            case 3 -> "全公司";
            default -> "自己";
        };
        return "无权查看该员工的数据（你只能查看" + label + "）。";
    }

    private String paragraph(PeopleDirectory.Employee applicant, int days, boolean assumedDays,
                             ApprovalChainVO chain) {
        StringBuilder sb = new StringBuilder();
        sb.append("按「").append(basis(chain)).append("」：");
        sb.append(applicant.employeeNo()).append("（").append(deptName(applicant)).append("）");
        sb.append("请假 ").append(days).append(" 天");
        if (assumedDays) {
            sb.append("（问题没给天数，按 ").append(DEFAULT_DAYS).append(" 天算）");
        }
        if (chain.getSteps().isEmpty()) {
            sb.append("，当前没有可用审批人");
        } else {
            sb.append("，审批链为 ");
            for (int i = 0; i < chain.getSteps().size(); i++) {
                ApprovalChainVO.Step step = chain.getSteps().get(i);
                if (i > 0) {
                    sb.append(" → ");
                }
                sb.append("第 ").append(step.getLevel()).append(" 级 ").append(step.getLabel()).append(' ');
                for (int j = 0; j < step.getCandidates().size(); j++) {
                    if (j > 0) {
                        sb.append('、');
                    }
                    ApprovalChainVO.Candidate candidate = step.getCandidates().get(j);
                    sb.append(candidate.getRealName());
                    if (candidate.getDeptName() != null) {
                        sb.append("（").append(candidate.getDeptName()).append("）");
                    }
                }
                if ("any".equals(step.getMode()) && step.getCandidates().size() > 1) {
                    sb.append(" 等 ").append(step.getCandidates().size()).append(" 人（或签，任一人即可）");
                } else if ("all".equals(step.getMode())) {
                    sb.append("（会签，需全员）");
                }
            }
        }
        sb.append('。');
        if (chain.isIncomplete()) {
            sb.append("注意：审批链不完整（").append(String.join("；", chain.getWarnings())).append("）。");
        }
        return sb.toString();
    }

    private static String basis(ApprovalChainVO chain) {
        if (!chain.getSteps().isEmpty() && chain.getSteps().get(0).getSource() != null) {
            String source = chain.getSteps().get(0).getSource();
            for (ApprovalChainVO.Rule rule : chain.getRules()) {
                if (source.equals(rule.getKey()) && rule.getConclusion() != null) {
                    return rule.getConclusion();
                }
            }
        }
        for (ApprovalChainVO.Rule rule : chain.getRules()) {
            if (rule.isMatched() && rule.getConclusion() != null) {
                return rule.getConclusion();
            }
        }
        return "当前审批规则";
    }

    private String deptName(PeopleDirectory.Employee applicant) {
        PeopleDirectory.Department dept = directory.department(applicant.departmentId());
        return dept == null || dept.name() == null ? "无部门" : dept.name();
    }

    private static String dataPath(PeopleDirectory.Employee applicant, int days) {
        return "semantic/approval-chain?employeeNo=" + applicant.employeeNo() + "&days=" + days;
    }
}
