package com.example.oa.business.semantic.service;

import com.example.oa.business.feign.EmployeeFeignClient;
import com.example.oa.business.semantic.dto.ApprovalChainRequest;
import com.example.oa.business.semantic.entity.SemanticRule;
import com.example.oa.business.semantic.support.SemanticRequestException;
import com.example.oa.business.semantic.vo.ApprovalChainVO;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.result.Result;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 审批链解析（B59）：四类 resolver、候选池去重/剔除、空池 incomplete、例外终局、约束拒绝。
 * <p>
 * 用真实规则库里那 6 条规则的 JSON 原文做夹具——测试挂了就是规则语义变了，
 * 不是"测试数据编的"。
 */
class ApprovalChainServiceTest {

    private SemanticRuleService ruleService;
    private FakeDirectory directory;
    private EmployeeFeignClient feign;
    private ApprovalChainService service;

    @BeforeEach
    void setUp() {
        ruleService = mock(SemanticRuleService.class);
        directory = new FakeDirectory();
        feign = mock(EmployeeFeignClient.class);
        service = new ApprovalChainService(ruleService, directory, feign);
        when(ruleService.enabledRules()).thenReturn(leaveRules());
        when(feign.getRoleUserIds("hr_director")).thenReturn(Result.success(List.of("u4")));
        when(feign.getRoleUserIds("general_manager")).thenReturn(Result.success(List.of("u2")));
    }

    @Test
    @DisplayName("5 天：部门负责人 + 上级部门负责人 两级")
    void fiveDays_twoLevels() {
        ApprovalChainVO vo = service.resolve(request("EMP9006", 5));

        assertThat(vo.getSteps()).hasSize(2);
        assertThat(vo.getSteps().get(0).getApprover()).isEqualTo("dept_manager");
        assertThat(vo.getSteps().get(0).getCandidates())
                .extracting(ApprovalChainVO.Candidate::getEmployeeNo).containsExactly("EMP0005");
        assertThat(vo.getSteps().get(1).getApprover()).isEqualTo("parent_dept_manager");
        assertThat(vo.getSteps().get(1).getCandidates())
                .extracting(ApprovalChainVO.Candidate::getRealName).containsExactly("陈雅琴");
        assertThat(vo.getSteps().get(0).getCandidates().get(0).getDeptName()).isEqualTo("人事组");
        assertThat(vo.getExplain()).contains("超过 3 天").contains("孙丽华").contains("陈雅琴");
        assertThat(vo.isIncomplete()).isFalse();
        assertThat(vo.getWarnings()).isEmpty();
        assertThat(vo.getRules()).anyMatch(r -> "leave_over_3_days_needs_dept_and_parent".equals(r.getKey())
                && r.isMatched());
    }

    @Test
    @DisplayName("部门负责人本人请假：例外命中，链只剩上级一级")
    void deptManagerSelf_onlyParent() {
        ApprovalChainVO vo = service.resolve(request("EMP0016", 5));

        assertThat(vo.getSteps()).hasSize(1);
        assertThat(vo.getSteps().get(0).getApprover()).isEqualTo("parent_dept_manager");
        assertThat(vo.getSteps().get(0).getCandidates())
                .extracting(ApprovalChainVO.Candidate::getEmployeeNo).containsExactly("EMP0002");
        assertThat(vo.getRules()).anyMatch(r -> "leave_dept_manager_self_goes_parent".equals(r.getKey())
                && "exception".equals(r.getKind()) && r.isMatched());
    }

    @Test
    @DisplayName("35 天：四级规则，但人事总监已是上级负责人 → 按 employeeNo 去重")
    void longLeave_dedupesSamePerson() {
        ApprovalChainVO vo = service.resolve(request("EMP9006", 35));

        assertThat(vo.getSteps()).hasSize(3);
        assertThat(vo.getSteps()).extracting(ApprovalChainVO.Step::getApprover)
                .containsExactly("dept_manager", "parent_dept_manager", "gm");
        assertThat(vo.getSteps().get(2).getLabel()).isEqualTo("总经理");
        assertThat(vo.getSteps().get(2).getCandidates())
                .extracting(ApprovalChainVO.Candidate::getEmployeeNo).containsExactly("EMP0002");
        assertThat(vo.getWarnings()).anySatisfy(w -> assertThat(w).contains("已去重").contains("陈雅琴"));
        assertThat(vo.isIncomplete()).isFalse();
        // 规则本身仍然是 4 级（去重只影响返回的级数，不改规则）
        assertThat(vo.getRules()).anyMatch(r -> "leave_over_30_days_needs_gm".equals(r.getKey())
                && r.isMatched() && r.getConclusion().contains("总经理"));
    }

    @Test
    @DisplayName("空池：角色没人 → 该级跳过、incomplete=true，不抛错")
    void emptyRolePool_incompleteButOk() {
        when(feign.getRoleUserIds("hr_director")).thenReturn(Result.success(List.of()));

        ApprovalChainVO vo = service.resolve(request("EMP9006", 10));

        assertThat(vo.getSteps()).hasSize(2);
        assertThat(vo.isIncomplete()).isTrue();
        assertThat(vo.getWarnings()).anySatisfy(w -> assertThat(w).contains("未配置审批人"));
        assertThat(vo.getExplain()).contains("不完整");
    }

    @Test
    @DisplayName("候选人就是申请人：剔除；再往上没人 → 该级跳过")
    void applicantExcluded() {
        ApprovalChainVO vo = service.resolve(request("EMP0002", 5));

        assertThat(vo.getSteps()).isEmpty();
        assertThat(vo.isIncomplete()).isTrue();
        assertThat(vo.getWarnings()).anySatisfy(w -> assertThat(w).contains("就是申请人本人"));
    }

    @Test
    @DisplayName("days<=0：命中 constraint，按业务拒绝抛 BusinessException")
    void zeroDays_rejected() {
        assertThatThrownBy(() -> service.resolve(request("EMP9006", 0)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("请假天数必须大于 0");
    }

    @Test
    @DisplayName("position: 前缀按岗位取候选池")
    void positionResolver() {
        when(ruleService.enabledRules()).thenReturn(List.of(
                rule("test_position", "requirement", 100,
                        "{\"all\":[{\"op\":\"gte\",\"field\":\"duration_days\",\"value\":1}]}",
                        "{\"require\":[\"position:财务总监\"],\"conclusion\":\"需财务总监审批\",\"reason\":\"岗位规则\"}")));

        ApprovalChainVO vo = service.resolve(request("EMP9006", 3));

        assertThat(vo.getSteps()).hasSize(1);
        assertThat(vo.getSteps().get(0).getApprover()).isEqualTo("position:财务总监");
        assertThat(vo.getSteps().get(0).getCandidates())
                .extracting(ApprovalChainVO.Candidate::getRealName).containsExactly("沈月华");
    }

    @Test
    @DisplayName("require 写对象 {approver,mode}：mode 透传（会签）")
    void objectRequireCarriesMode() {
        when(ruleService.enabledRules()).thenReturn(List.of(
                rule("test_all", "requirement", 100,
                        "{\"all\":[{\"op\":\"gte\",\"field\":\"duration_days\",\"value\":1}]}",
                        "{\"require\":[{\"approver\":\"dept_manager\",\"mode\":\"all\"}],"
                                + "\"conclusion\":\"需部门负责人会签\"}")));

        ApprovalChainVO vo = service.resolve(request("EMP9006", 3));

        assertThat(vo.getSteps()).hasSize(1);
        assertThat(vo.getSteps().get(0).getMode()).isEqualTo("all");
    }

    @Test
    @DisplayName("员工不存在：调用方错误（400），不是 500")
    void unknownEmployee_badRequest() {
        assertThatThrownBy(() -> service.resolve(request("EMP999999", 3)))
                .isInstanceOf(SemanticRequestException.class)
                .hasMessageContaining("员工不存在");
    }

    // ---------------------------------------------------------------- 夹具

    private static ApprovalChainRequest request(String employeeNo, int days) {
        ApprovalChainRequest request = new ApprovalChainRequest();
        request.setEmployeeNo(employeeNo);
        request.setDays(days);
        request.setLeaveType("ANNUAL");
        return request;
    }

    private static List<SemanticRule> leaveRules() {
        return new ArrayList<>(List.of(
                rule("leave_1_to_3_days_needs_dept_manager", "requirement", 100,
                        "{\"all\":[{\"op\":\"gte\",\"field\":\"duration_days\",\"value\":1},"
                                + "{\"op\":\"lte\",\"field\":\"duration_days\",\"value\":3}]}",
                        "{\"reason\":\"请假 1–3 天由部门负责人审批\",\"require\":[\"dept_manager\"],"
                                + "\"conclusion\":\"需部门负责人审批\"}"),
                rule("leave_over_3_days_needs_dept_and_parent", "requirement", 100,
                        "{\"all\":[{\"op\":\"gt\",\"field\":\"duration_days\",\"value\":3}]}",
                        "{\"reason\":\"请假超过 3 天需上级审批\","
                                + "\"require\":[\"dept_manager\",\"parent_dept_manager\"],"
                                + "\"conclusion\":\"需部门负责人 + 上级部门负责人审批\"}"),
                rule("leave_over_7_days_needs_hr_director", "requirement", 110,
                        "{\"all\":[{\"op\":\"gt\",\"field\":\"duration_days\",\"value\":7}]}",
                        "{\"reason\":\"请假超过 7 天需人事总监会签\","
                                + "\"require\":[\"dept_manager\",\"parent_dept_manager\",\"hr_director\"],"
                                + "\"conclusion\":\"需部门负责人 + 上级部门负责人 + 人事总监审批\"}"),
                rule("leave_over_30_days_needs_gm", "requirement", 120,
                        "{\"all\":[{\"op\":\"gt\",\"field\":\"duration_days\",\"value\":30}]}",
                        "{\"reason\":\"连续请假超过 30 天须总经理批准\","
                                + "\"require\":[\"dept_manager\",\"parent_dept_manager\",\"hr_director\",\"gm\"],"
                                + "\"conclusion\":\"需部门负责人 + 上级部门负责人 + 人事总监 + 总经理审批\"}"),
                rule("leave_dept_manager_self_goes_parent", "exception", 100,
                        "{\"all\":[{\"op\":\"eq\",\"field\":\"applicant_is_dept_manager\",\"value\":true}]}",
                        "{\"reason\":\"自己不能审批自己的请假\",\"require\":[\"parent_dept_manager\"],"
                                + "\"conclusion\":\"部门负责人本人请假由上级部门负责人审批\"}"),
                rule("leave_duration_must_be_positive", "constraint", 100,
                        "{\"all\":[{\"op\":\"lte\",\"field\":\"duration_days\",\"value\":0}]}",
                        "{\"reason\":\"天数为 0 或负数不是有效申请\",\"conclusion\":\"请假天数必须大于 0\"}")));
    }

    private static SemanticRule rule(String key, String kind, int priority, String when, String then) {
        SemanticRule rule = new SemanticRule();
        rule.setRuleKey(key);
        rule.setLabelZh(key);
        rule.setKind(kind);
        rule.setPriority(priority);
        rule.setWhenJson(when);
        rule.setThenJson(then);
        rule.setEnabled(1);
        rule.setSource("system");
        return rule;
    }

    /** 内存版的目录：只放审批链用得到的 6 个人、5 个部门。 */
    private static final class FakeDirectory extends PeopleDirectory {

        private final Map<String, Employee> byId = new LinkedHashMap<>();
        private final Map<String, Employee> byNo = new LinkedHashMap<>();
        private final Map<String, Department> departments = new LinkedHashMap<>();

        FakeDirectory() {
            super(null);
            employee("e5", "u5", "EMP0005", "孙丽华", "d4", "人事组长");
            employee("e4", "u4", "EMP0004", "陈雅琴", "d3", "人事行政总监");
            employee("e2", "u2", "EMP0002", "周建国", "d2", "总经理");
            employee("demo-e-9006", "demo-u-9006", "EMP9006", "王子涵", "d4", "人事专员");
            employee("e16", "u16", "EMP0016", "谢志强", "d10", "市场运营总监");
            employee("e22", "u22", "EMP0022", "沈月华", "d14", "财务总监");
            department("d1", null, "某某某有限公司", "e2");
            department("d2", "d1", "总经理办公室", "e2");
            department("d3", "d1", "行政人事部", "e4");
            department("d4", "d3", "人事组", "e5");
            department("d10", "d1", "市场运营部", "e16");
            department("d14", "d1", "财务部", "e22");
        }

        private void employee(String id, String userId, String no, String name, String dept, String position) {
            Employee employee = new Employee(id, userId, no, name, dept, position, 1);
            byId.put(id, employee);
            byNo.put(no, employee);
        }

        private void department(String id, String parentId, String name, String managerId) {
            departments.put(id, new Department(id, parentId, name, managerId, 1));
        }

        @Override
        public Employee byId(String employeeId) {
            return byId.get(employeeId);
        }

        @Override
        public Employee byNo(String employeeNo) {
            return byNo.get(employeeNo);
        }

        @Override
        public List<Employee> byUserIds(Collection<String> userIds) {
            List<Employee> out = new ArrayList<>();
            for (Employee employee : byId.values()) {
                if (userIds.contains(employee.userId())) {
                    out.add(employee);
                }
            }
            return out;
        }

        @Override
        public List<Employee> byPosition(String position) {
            return byId.values().stream().filter(e -> position.equals(e.position())).toList();
        }

        @Override
        public List<Employee> byDepartment(String departmentId) {
            return byId.values().stream().filter(e -> departmentId.equals(e.departmentId())).toList();
        }

        @Override
        public Department department(String departmentId) {
            return departments.get(departmentId);
        }

        @Override
        public Department departmentByName(String name) {
            return departments.values().stream().filter(d -> name != null && d.name().contains(name))
                    .findFirst().orElse(null);
        }
    }
}
