package com.example.oa.system.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;

import com.example.oa.common.exception.BusinessException;
import com.example.oa.system.mapper.DepartmentMapper;
import com.example.oa.system.mapper.EmployeeMapper;
import com.example.oa.system.mapper.EmployeeReportRelationMapper;
import com.example.oa.system.mapper.RoleMapper;
import com.example.oa.system.mapper.SysUserRoleMapper;
import com.example.oa.system.mapper.UserMapper;
import com.example.oa.system.pojo.dto.EmployeePageDTO;
import com.example.oa.system.pojo.entity.EmployeeReportRelation;
import com.example.oa.system.pojo.entity.SysRole;
import com.example.oa.system.pojo.vo.EmployeeVO;
import com.example.oa.system.pojo.vo.RoleOptionVO;

@ExtendWith(MockitoExtension.class)
class EmployeeServiceImplTest {
    @Mock private EmployeeMapper employeeMapper;
    @Mock private UserMapper userMapper;
    @Mock private SysUserRoleMapper userRoleMapper;
    @Mock private RoleMapper roleMapper;
    @Mock private EmployeeReportRelationMapper reportRelationMapper;
    @Mock private DepartmentMapper departmentMapper;
    @Mock private EmployeeVO employeeVO;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
    @InjectMocks private EmployeeServiceImpl service;

    @Test
    void page_shouldNotQueryRoles_whenUserIdIsNull() {
        EmployeePageDTO dto = new EmployeePageDTO();
        EmployeeVO vo = new EmployeeVO();
        vo.setUserId(null);
        ArrayList<EmployeeVO> list = new ArrayList<>();
        list.add(vo);
        Page<EmployeeVO> page = new Page<>();
        page.setRecords(list);
        when(employeeMapper.selectPageWithDept(any(), any(), any(), any(), any(), any())).thenReturn(page);

        IPage<EmployeeVO> result = service.page(dto, null);

        assertEquals(1, result.getRecords().size());
        verify(userRoleMapper, never()).selectList(any());
    }

    @Test
    void page_shouldResolveSubordinateChainAndExcludeSelf() {
        EmployeePageDTO dto = new EmployeePageDTO();
        dto.setRelation("subordinate");
        when(reportRelationMapper.selectList(any())).thenReturn(
                List.of(relation("E1", "E2"), relation("E1", "E3")),
                List.of(relation("E2", "E4")),
                List.of(),
                List.of());
        when(employeeMapper.selectPageWithDept(any(), any(), any(), any(), any(), any()))
                .thenReturn(new Page<>());

        service.page(dto, "E1");

        ArgumentCaptor<List<String>> ids = listCaptor();
        verify(employeeMapper).selectPageWithDept(any(), any(), any(), any(), any(), ids.capture());
        assertEquals(Set.of("E2", "E3", "E4"), new HashSet<>(ids.getValue()));
        assertFalse(ids.getValue().contains("E1"));
    }

    @Test
    void page_shouldResolveSuperiorChainAndStopOnCycle() {
        EmployeePageDTO dto = new EmployeePageDTO();
        dto.setRelation("superior");
        when(reportRelationMapper.selectList(any())).thenReturn(
                List.of(relation("S1", "E1")),
                List.of(relation("S2", "S1"), relation("E1", "S1")),
                List.of());
        when(employeeMapper.selectPageWithDept(any(), any(), any(), any(), any(), any()))
                .thenReturn(new Page<>());

        service.page(dto, "E1");

        ArgumentCaptor<List<String>> ids = listCaptor();
        verify(employeeMapper).selectPageWithDept(any(), any(), any(), any(), any(), ids.capture());
        assertEquals(List.of("S1", "S2"), ids.getValue());
    }

    @Test
    void page_shouldReturnEmpty_whenRelationChainIsEmpty() {
        EmployeePageDTO dto = new EmployeePageDTO();
        dto.setRelation("subordinate");
        when(reportRelationMapper.selectList(any())).thenReturn(List.of());

        IPage<EmployeeVO> result = service.page(dto, "E1");

        assertEquals(0, result.getTotal());
        assertTrue(result.getRecords().isEmpty());
        verify(employeeMapper, never()).selectPageWithDept(any(), any(), any(), any(), any(), any());
    }

    @Test
    void page_shouldPassRoleIdAndKeywordToMapper() {
        EmployeePageDTO dto = new EmployeePageDTO();
        dto.setRoleId("r4");
        dto.setKeyword("张");
        when(employeeMapper.selectPageWithDept(any(), any(), any(), any(), any(), any()))
                .thenReturn(new Page<>());

        service.page(dto, "E1");

        verify(employeeMapper).selectPageWithDept(any(), eq("张"), any(), any(), eq("r4"), any());
    }

    @Test
    void page_shouldRejectUnsupportedRelation() {
        EmployeePageDTO dto = new EmployeePageDTO();
        dto.setRelation("foo");

        BusinessException ex = assertThrows(BusinessException.class, () -> service.page(dto, "E1"));

        assertTrue(ex.getMessage().contains("不支持的员工关系筛选"));
    }

    @Test
    void roleOptions_shouldReturnOnlyEnabledRolesWithIdAndName() {
        SysRole enabled = new SysRole();
        enabled.setId("r1");
        enabled.setName("普通员工");
        enabled.setStatus(1);
        SysRole disabled = new SysRole();
        disabled.setId("r0");
        disabled.setName("停用角色");
        disabled.setStatus(0);
        when(roleMapper.selectList(any())).thenReturn(List.of(enabled, disabled));

        List<RoleOptionVO> options = service.roleOptions();

        assertEquals(1, options.size());
        assertEquals("r1", options.get(0).getId());
        assertEquals("普通员工", options.get(0).getName());
    }

    @Test
    void testCountActive() {

    }

    @Test
    void testCreate() {

    }

    @Test
    void testDelete() {

    }

    @Test
    void testGetById() {

    }

    @Test
    void testGetDirectSubordinateIds() {

    }

    @Test
    void testGetEmployeeIdsByDepartments() {

    }

    @Test
    void testGetSubordinateIds() {

    }

    @Test
    void testGetSubordinateTree() {

    }

    @Test
    void testUpdate() {

    }

    private static EmployeeReportRelation relation(String superiorId, String subordinateId) {
        EmployeeReportRelation relation = new EmployeeReportRelation();
        relation.setSuperiorId(superiorId);
        relation.setSubordinateId(subordinateId);
        return relation;
    }

    @SuppressWarnings("unchecked")
    private static ArgumentCaptor<List<String>> listCaptor() {
        return ArgumentCaptor.forClass(List.class);
    }
}
