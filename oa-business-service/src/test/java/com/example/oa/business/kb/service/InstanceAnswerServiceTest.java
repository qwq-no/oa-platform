package com.example.oa.business.kb.service;

import com.example.oa.business.context.UserContext;
import com.example.oa.business.feign.DepartmentFeignClient;
import com.example.oa.business.feign.EmployeeFeignClient;
import com.example.oa.business.pojo.dto.EmployeeInternalDTO;
import com.example.oa.business.semantic.service.ApprovalChainService;
import com.example.oa.business.semantic.service.PeopleDirectory;
import com.example.oa.business.semantic.vo.ApprovalChainVO;
import com.example.oa.business.support.DataScopeService;
import com.example.oa.common.result.Result;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 实例通道的数据范围（B103）：本人永远可看，超范围不调审批链。
 * <p>
 * 制度题的无权限 note 已随 {@link KbIntentService} 去掉；这里只覆盖实例通道的 scope 矩阵。
 */
class InstanceAnswerServiceTest {

    private ApprovalChainService chainService;
    private PeopleDirectory directory;
    private EmployeeFeignClient employeeFeignClient;
    private DepartmentFeignClient departmentFeignClient;
    private InstanceAnswerService service;

    @BeforeEach
    void setUp() {
        chainService = mock(ApprovalChainService.class);
        directory = mock(PeopleDirectory.class);
        employeeFeignClient = mock(EmployeeFeignClient.class);
        departmentFeignClient = mock(DepartmentFeignClient.class);
        service = new InstanceAnswerService(chainService, directory,
                new DataScopeService(employeeFeignClient, departmentFeignClient));
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    private static PeopleDirectory.Employee employee(String id, String no, String name, String deptId) {
        return new PeopleDirectory.Employee(id, "u-" + id, no, name, deptId, "员工", 1);
    }

    private static KbIntentService.Decision instanceDecision(String employeeNo) {
        return new KbIntentService.Decision("instance", employeeNo, null, 1, "annual", null, false, null);
    }

    private static ApprovalChainVO chain() {
        ApprovalChainVO chain = new ApprovalChainVO();
        chain.setExplain("申请人请假 1 天，由部门负责人审批");
        ApprovalChainVO.Step step = new ApprovalChainVO.Step();
        step.setLevel(1);
        step.setLabel("部门负责人");
        step.setMode("any");
        step.setSource("r1");
        ApprovalChainVO.Candidate candidate = new ApprovalChainVO.Candidate();
        candidate.setEmployeeNo("EMP0002");
        candidate.setRealName("周建国");
        candidate.setDeptName("总经理办公室");
        step.setCandidates(List.of(candidate));
        chain.setSteps(List.of(step));
        ApprovalChainVO.Rule rule = new ApprovalChainVO.Rule();
        rule.setKey("r1");
        rule.setMatched(true);
        rule.setConclusion("请假 1 天由部门负责人审批");
        chain.setRules(List.of(rule));
        return chain;
    }

    private void stubChain() {
        when(chainService.resolve(any())).thenReturn(chain());
    }

    @Test
    @DisplayName("员工问自己（scope=1）：有答案，dataPath 指向本人")
    void self_scope1_allowed() {
        UserContext.set("u1", "E1", List.of("kb:ask"), 1);
        when(directory.byId("E1")).thenReturn(employee("E1", "EMP0001", "张三", "d10"));
        when(directory.department("d10")).thenReturn(
                new PeopleDirectory.Department("d10", null, "研发组", "E1", 1));
        stubChain();

        InstanceAnswerService.Instance instance = service.answer("我请假谁批", instanceDecision(null));

        assertThat(instance.answer()).contains("EMP0001").contains("审批链为");
        assertThat(instance.dataPath()).contains("employeeNo=EMP0001");
        assertThat(instance.chain()).isNotNull();
        verify(chainService).resolve(any());
    }

    @Test
    @DisplayName("员工问别人（scope=1）：无权文案，不调审批链，无 dataPath，不出现他人姓名")
    void other_scope1_denied() {
        UserContext.set("u1", "E1", List.of("kb:ask"), 1);
        when(directory.byNo("EMP9002")).thenReturn(employee("E2", "EMP9002", "李四", "d10"));

        InstanceAnswerService.Instance instance = service.answer("EMP9002 请假谁批", instanceDecision("EMP9002"));

        assertThat(instance.answer()).contains("无权查看").contains("你只能查看自己");
        assertThat(instance.answer()).doesNotContain("李四");
        assertThat(instance.dataPath()).isNull();
        assertThat(instance.explain()).isNull();
        assertThat(instance.chain()).isNull();
        verify(chainService, never()).resolve(any());
    }

    @Test
    @DisplayName("组长问本组（scope=2）：有答案")
    void leader_scope2_groupMember_allowed() {
        UserContext.set("u2", "E2", List.of("kb:ask"), 2);
        when(employeeFeignClient.getById("E2")).thenReturn(Result.success(employeeDto("E2", "d20")));
        when(departmentFeignClient.getSubDeptIds("d20")).thenReturn(Result.success(List.of()));
        when(employeeFeignClient.getEmployeeIdsByDepts(List.of("d20")))
                .thenReturn(Result.success(List.of("E2", "E3")));
        when(directory.byNo("EMP9003")).thenReturn(employee("E3", "EMP9003", "王五", "d20"));
        when(directory.department("d20")).thenReturn(
                new PeopleDirectory.Department("d20", null, "一组", "E2", 1));
        stubChain();

        InstanceAnswerService.Instance instance = service.answer("EMP9003 请假谁批", instanceDecision("EMP9003"));

        assertThat(instance.dataPath()).contains("employeeNo=EMP9003");
        assertThat(instance.chain()).isNotNull();
        verify(chainService).resolve(any());
    }

    @Test
    @DisplayName("组长问别组（scope=2）：无权文案，不调审批链")
    void leader_scope2_otherGroup_denied() {
        UserContext.set("u2", "E2", List.of("kb:ask"), 2);
        when(employeeFeignClient.getById("E2")).thenReturn(Result.success(employeeDto("E2", "d20")));
        when(departmentFeignClient.getSubDeptIds("d20")).thenReturn(Result.success(List.of()));
        when(employeeFeignClient.getEmployeeIdsByDepts(List.of("d20")))
                .thenReturn(Result.success(List.of("E2", "E3")));
        when(directory.byNo("EMP9009")).thenReturn(employee("E9", "EMP9009", "赵六", "d90"));
        when(directory.department("d90")).thenReturn(
                new PeopleDirectory.Department("d90", null, "二组", "E9", 1));

        InstanceAnswerService.Instance instance = service.answer("EMP9009 请假谁批", instanceDecision("EMP9009"));

        assertThat(instance.answer()).contains("无权查看").contains("你只能查看本部门");
        assertThat(instance.answer()).doesNotContain("赵六");
        assertThat(instance.dataPath()).isNull();
        assertThat(instance.chain()).isNull();
        verify(chainService, never()).resolve(any());
    }

    @Test
    @DisplayName("scope=3（EMP0005）问谁：有答案，与改前一致")
    void scope3_anyEmployee_allowed() {
        UserContext.set("u5", "E5", List.of("kb:ask"), 3);
        when(directory.byNo("EMP9009")).thenReturn(employee("E9", "EMP9009", "赵六", "d90"));
        when(directory.department("d90")).thenReturn(
                new PeopleDirectory.Department("d90", null, "二组", "E9", 1));
        stubChain();

        InstanceAnswerService.Instance instance = service.answer("EMP9009 请假谁批", instanceDecision("EMP9009"));

        assertThat(instance.dataPath()).contains("employeeNo=EMP9009");
        assertThat(instance.chain()).isNotNull();
        verify(chainService).resolve(any());
    }

    @Test
    @DisplayName("问题指向的员工找不到：仍走原来的「没找到」文案")
    void applicantNotFound_keepsExistingMessage() {
        UserContext.set("u1", "E1", List.of("kb:ask"), 1);
        when(directory.byNo("EMP9999")).thenReturn(null);
        when(directory.byId("EMP9999")).thenReturn(null);
        when(directory.byId("E1")).thenReturn(null);

        InstanceAnswerService.Instance instance = service.answer("EMP9999 请假谁批", instanceDecision("EMP9999"));

        assertThat(instance.answer()).contains("没有找到问题里指向的员工");
        assertThat(instance.dataPath()).isNull();
        verify(chainService, never()).resolve(any());
    }

    private static EmployeeInternalDTO employeeDto(String id, String deptId) {
        EmployeeInternalDTO dto = new EmployeeInternalDTO();
        dto.setId(id);
        dto.setDepartmentId(deptId);
        return dto;
    }
}
