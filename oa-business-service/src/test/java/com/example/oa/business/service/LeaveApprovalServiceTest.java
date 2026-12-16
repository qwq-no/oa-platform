package com.example.oa.business.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.example.oa.business.mapper.LeaveApprovalStepMapper;
import com.example.oa.business.pojo.dto.NotificationPublishDTO;
import com.example.oa.business.pojo.entity.LeaveApprovalStep;
import com.example.oa.business.pojo.entity.LeaveRequest;
import com.example.oa.business.semantic.service.ApprovalChainService;
import com.example.oa.business.semantic.service.PeopleDirectory;
import com.example.oa.business.semantic.vo.ApprovalChainVO;
import com.example.oa.common.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** B60 审批链落地：算链→快照、缺人拒单、候选人校验、展示字段、逐级通知。 */
class LeaveApprovalServiceTest {

    private ApprovalChainService chainService;
    private PeopleDirectory directory;
    private LeaveApprovalStepMapper stepMapper;
    private NotificationService notificationService;
    private LeaveApprovalService service;

    @BeforeEach
    void setUp() {
        chainService = mock(ApprovalChainService.class);
        directory = mock(PeopleDirectory.class);
        stepMapper = mock(LeaveApprovalStepMapper.class);
        notificationService = mock(NotificationService.class);
        service = new LeaveApprovalService(chainService, directory, stepMapper, notificationService);

        when(directory.byId("e5")).thenReturn(employee("e5", "u5", "EMP9006", "王子涵", "d4"));
        when(directory.byId("e5m")).thenReturn(employee("e5m", "u5m", "EMP0005", "孙丽华", "d4"));
        when(directory.byId("e4")).thenReturn(employee("e4", "u4", "EMP0004", "陈雅琴", "d3"));
        when(directory.byNo("EMP0005")).thenReturn(employee("e5m", "u5m", "EMP0005", "孙丽华", "d4"));
        when(directory.byNo("EMP0004")).thenReturn(employee("e4", "u4", "EMP0004", "陈雅琴", "d3"));
        // B69：无姓名时回填流程照样跑（默认空映射）
        when(directory.employeeNames(any())).thenReturn(Map.of());
        when(directory.departmentNames(any())).thenReturn(Map.of());
    }

    private PeopleDirectory.Employee employee(String id, String userId, String no, String name, String dept) {
        return new PeopleDirectory.Employee(id, userId, no, name, dept, "员工", 1);
    }

    private ApprovalChainVO.Candidate candidate(String no, String name) {
        ApprovalChainVO.Candidate c = new ApprovalChainVO.Candidate();
        c.setEmployeeNo(no);
        c.setRealName(name);
        c.setDeptName("人事组");
        return c;
    }

    private ApprovalChainVO chain(String... levels) {
        ApprovalChainVO vo = new ApprovalChainVO();
        int level = 1;
        for (String label : levels) {
            ApprovalChainVO.Step step = new ApprovalChainVO.Step();
            step.setLevel(level++);
            step.setApprover("dept_manager");
            step.setLabel(label);
            step.setMode("any");
            step.setSource("leave_over_3_days_needs_dept_and_parent");
            step.setCandidates(List.of(level == 2 ? candidate("EMP0005", "孙丽华") : candidate("EMP0004", "陈雅琴")));
            vo.getSteps().add(step);
        }
        return vo;
    }

    @Test
    void plan_maps_candidates_to_employee_ids() {
        when(chainService.resolve(any())).thenReturn(chain("部门负责人", "上级部门负责人"));

        LeaveApprovalService.Plan plan = service.plan("e5", "annual", 5, "2026-12-15");

        assertEquals(2, plan.steps().size());
        assertEquals(1, plan.steps().get(0).level());
        assertEquals("部门负责人", plan.steps().get(0).label());
        assertEquals("e5m", plan.steps().get(0).candidates().get(0).employeeId());
        assertEquals("u5m", plan.steps().get(0).candidates().get(0).userId(), "通知要用账号 id");
        assertEquals("e4", plan.steps().get(1).candidates().get(0).employeeId());
        assertTrue(plan.chainJson().contains("\"employeeId\":\"e5m\""), plan.chainJson());
        assertEquals(2, plan.steps().size());
    }

    @Test
    void plan_incomplete_rejected_with_level_label() {
        ApprovalChainVO vo = chain("部门负责人");
        vo.setIncomplete(true);
        vo.setWarnings(List.of("第 3 级「人事总监」无可用审批人，该级跳过"));
        when(chainService.resolve(any())).thenReturn(vo);

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.plan("e5", "annual", 5, "2026-12-15"));

        assertTrue(e.getMsg().startsWith("未配置审批人："), e.getMsg());
        assertTrue(e.getMsg().contains("第 3 级「人事总监」"), e.getMsg());
    }

    @Test
    void plan_empty_chain_rejected() {
        ApprovalChainVO vo = new ApprovalChainVO();
        when(chainService.resolve(any())).thenReturn(vo);

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.plan("e5", "annual", 5, "2026-12-15"));
        assertEquals("未配置审批人：未匹配到可用的审批人", e.getMsg());
    }

    @Test
    void insertSteps_first_pending_rest_waiting() {
        when(chainService.resolve(any())).thenReturn(chain("部门负责人", "上级部门负责人"));

        LeaveApprovalService.Plan plan = service.plan("e5", "annual", 5, "2026-12-15");
        service.insertSteps("L1", plan);

        ArgumentCaptor<LeaveApprovalStep> captor = ArgumentCaptor.forClass(LeaveApprovalStep.class);
        verify(stepMapper, org.mockito.Mockito.times(2)).insert(captor.capture());
        assertEquals(LeaveApprovalStep.PENDING, captor.getAllValues().get(0).getDecision());
        assertEquals(LeaveApprovalStep.WAITING, captor.getAllValues().get(1).getDecision());
        assertTrue(captor.getAllValues().get(0).getCandidatesJson().contains("EMP0005"));
        assertNotNull(captor.getAllValues().get(1).getLabel());
    }

    @Test
    void isCandidate_matches_by_employee_id_not_name() {
        LeaveApprovalStep step = step(1, "部门负责人", LeaveApprovalStep.PENDING,
                "[{\"employeeId\":\"e5m\",\"employeeNo\":\"EMP0005\",\"realName\":\"孙丽华\",\"deptName\":\"人事组\"}]");

        assertTrue(service.isCandidate(step, "e5m"));
        assertFalse(service.isCandidate(step, "e9"), "同名/他人不应命中");
        assertFalse(service.isCandidate(step, null));
        assertFalse(service.isCandidate(step(1, "部门负责人", "pending", null), "e5m"));
    }

    @Test
    void fillDisplay_sets_label_and_chain() {
        LeaveRequest leave = new LeaveRequest();
        leave.setId("L1");
        leave.setStatus("pending");
        leave.setCurrentLevel(2);
        leave.setTotalLevels(2);
        LeaveApprovalStep first = step(1, "部门负责人", LeaveApprovalStep.APPROVED, "[]");
        first.setDecidedBy("e5m");
        first.setComment("同意");
        when(stepMapper.selectList(any(QueryWrapper.class))).thenReturn(List.of(
                first, step(2, "上级部门负责人", LeaveApprovalStep.PENDING, "[]")));

        service.fillDisplay(leave);

        assertEquals("上级部门负责人", leave.getCurrentLabel());
        assertEquals(2, leave.getChain().size());
        assertEquals("部门负责人", leave.getChain().get(0).getLabel());
        assertEquals(LeaveApprovalStep.APPROVED, leave.getChain().get(0).getDecision());
        assertEquals("孙丽华", leave.getChain().get(0).getDecidedByName());
        assertEquals("同意", leave.getChain().get(0).getComment());
        assertEquals(LeaveApprovalStep.PENDING, leave.getChain().get(1).getDecision());
    }

    @Test
    void notifyLevel_publishes_to_all_candidate_users() {
        LeaveRequest leave = new LeaveRequest();
        leave.setId("L1");
        leave.setEmployeeId("e5");
        leave.setStartDate("2026-12-15");
        leave.setEndDate("2026-12-19");
        leave.setDurationDays(5.0);
        List<LeaveApprovalService.Candidate> candidates = List.of(
                new LeaveApprovalService.Candidate("e5m", "EMP0005", "孙丽华", "人事组", "u5m"),
                new LeaveApprovalService.Candidate("e4", "EMP0004", "陈雅琴", "行政人事部", "u4"));

        service.notifyLevel(leave, new LeaveApprovalService.PlannedStep(1, "dept_manager", "部门负责人", "any", candidates));

        ArgumentCaptor<NotificationPublishDTO> captor = ArgumentCaptor.forClass(NotificationPublishDTO.class);
        verify(notificationService).publish(eq("e5"), captor.capture());
        assertEquals("请假待审批", captor.getValue().getTitle());
        assertEquals("leave_approval", captor.getValue().getBizType());
        assertEquals("L1", captor.getValue().getBizId());
        assertEquals(List.of("u5m", "u4"), captor.getValue().getTargetUserIds());
        assertTrue(captor.getValue().getContent().contains("第 1 级「部门负责人」"));
    }

    @Test
    void notifyLevel_swallows_failure() {
        LeaveRequest leave = new LeaveRequest();
        leave.setId("L1");
        leave.setEmployeeId("e5");
        doThrow(new IllegalStateException("通知服务挂了")).when(notificationService).publish(anyString(), any());

        service.notifyLevel(leave, new LeaveApprovalService.PlannedStep(1, "dept_manager", "部门负责人", "any",
                List.of(new LeaveApprovalService.Candidate("e5m", "EMP0005", "孙丽华", "人事组", "u5m"))));
        // 不抛异常即通过：通知是副产品，不能把提交/审批带崩
    }

    @Test
    void announce_nothing_when_no_user_account() {
        LeaveRequest leave = new LeaveRequest();
        leave.setId("L1");
        leave.setEmployeeId("e5");
        service.notifyLevel(leave, new LeaveApprovalService.PlannedStep(1, "dept_manager", "部门负责人", "any",
                List.of(new LeaveApprovalService.Candidate("eX", "EMP9999", "无账号", "人事组", null))));

        verify(notificationService, never()).publish(anyString(), any());
    }

    @Test
    void fillDisplay_fills_applicant_department_and_approver_names() {
        LeaveRequest leave = new LeaveRequest();
        leave.setId("L1");
        leave.setEmployeeId("e5");
        leave.setDepartmentId("d4");
        leave.setApproverId("e5m");
        when(stepMapper.selectList(any(QueryWrapper.class))).thenReturn(List.of());
        when(directory.employeeNames(any())).thenReturn(Map.of("e5", "王子涵", "e5m", "孙丽华"));
        when(directory.departmentNames(any())).thenReturn(Map.of("d4", "产品研发部"));

        service.fillDisplay(leave);

        assertEquals("王子涵", leave.getEmployeeName());
        assertEquals("产品研发部", leave.getDepartmentName());
        assertEquals("孙丽华", leave.getApproverName());
        assertTrue(leave.getChain().isEmpty());
    }

    @Test
    void fillDisplay_keeps_null_for_missing_department_and_unapproved_order() {
        LeaveRequest leave = new LeaveRequest();
        leave.setId("L2");
        leave.setEmployeeId("eUnknown");
        // 部门为空、还没人批（approver_id 为空）
        when(stepMapper.selectList(any(QueryWrapper.class))).thenReturn(List.of());

        service.fillDisplay(leave);

        assertNull(leave.getEmployeeName());
        assertNull(leave.getDepartmentName());
        assertNull(leave.getApproverName(), "未批的单不能瞎填审批人");
    }

    @Test
    void fillDisplay_multi_level_approver_name_is_last_level_decider() {
        LeaveRequest leave = new LeaveRequest();
        leave.setId("L1"); // step() 默认 leaveId=L1
        leave.setEmployeeId("e5");
        leave.setDepartmentId(null);
        leave.setApproverId("e4"); // 最后一级（陈雅琴）批完才写 approver_id
        LeaveApprovalStep first = step(1, "部门负责人", LeaveApprovalStep.APPROVED, "[]");
        first.setDecidedBy("e5m");
        LeaveApprovalStep second = step(2, "上级部门负责人", LeaveApprovalStep.APPROVED, "[]");
        second.setDecidedBy("e4");
        when(stepMapper.selectList(any(QueryWrapper.class))).thenReturn(List.of(first, second));
        when(directory.employeeNames(any())).thenReturn(Map.of("e5", "王子涵", "e4", "陈雅琴"));

        service.fillDisplay(leave);

        assertEquals("陈雅琴", leave.getApproverName());
        assertEquals("陈雅琴", leave.getChain().get(1).getDecidedByName());
        assertNull(leave.getDepartmentName());
    }

    private LeaveApprovalStep step(int level, String label, String decision, String candidatesJson) {
        LeaveApprovalStep step = new LeaveApprovalStep();
        step.setId("s" + level);
        step.setLeaveId("L1");
        step.setLevel(level);
        step.setLabel(label);
        step.setDecision(decision);
        step.setCandidatesJson(candidatesJson);
        return step;
    }
}
