package com.example.oa.system.service.impl;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.system.mapper.EmployeeMapper;
import com.example.oa.system.mapper.MenuMapper;
import com.example.oa.system.mapper.RoleMapper;
import com.example.oa.system.mapper.SysRoleMenuMapper;
import com.example.oa.system.mapper.SysUserRoleMapper;
import com.example.oa.system.pojo.dto.RoleUserPageDTO;
import com.example.oa.system.pojo.entity.SysRole;
import com.example.oa.system.pojo.vo.EmployeeVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** B94：按角色分页查成员明细（角色页展开 + 远程搜索的数据源）。 */
class RoleServiceImplPageUsersTest {

    private RoleMapper roleMapper;
    private SysUserRoleMapper userRoleMapper;
    private EmployeeMapper employeeMapper;
    private RoleServiceImpl service;

    @BeforeEach
    void setUp() {
        roleMapper = mock(RoleMapper.class);
        userRoleMapper = mock(SysUserRoleMapper.class);
        employeeMapper = mock(EmployeeMapper.class);
        service = new RoleServiceImpl(roleMapper, mock(SysRoleMenuMapper.class),
                userRoleMapper, mock(MenuMapper.class), employeeMapper);
    }

    @Test
    void 有用户时返回记录与绑定总数() {
        when(roleMapper.selectById("r5")).thenReturn(role("r5", 1, null));
        stubMapperPage(vo("e1", "u1", "EMP0001", "赵乾程"), vo("e2", "u2", "EMP0002", "孙丽华"));
        when(userRoleMapper.selectCount(any())).thenReturn(125L);

        var result = service.pageUsers("r5", new RoleUserPageDTO());

        assertEquals(2, result.getRecords().size());
        assertEquals("赵乾程", result.getRecords().get(0).getRealName());
        assertEquals("人事组", result.getRecords().get(0).getDepartmentName());
        assertEquals(125L, result.getTotal(), "total 是绑定数，不是本页行数");
        assertEquals(1L, result.getPages());
        verify(employeeMapper).selectPageByRole(any(), any(), any());
    }

    @Test
    void 无用户时返回空表且total为0() {
        when(roleMapper.selectById("r7")).thenReturn(role("r7", 1, null));
        stubMapperPage();
        when(userRoleMapper.selectCount(any())).thenReturn(0L);

        var result = service.pageUsers("r7", new RoleUserPageDTO());

        assertNotNull(result.getRecords(), "records 不能是 null");
        assertTrue(result.getRecords().isEmpty());
        assertEquals(0L, result.getTotal());
        assertEquals(0L, result.getPages());
    }

    @Test
    void 角色不存在抛业务异常且不查员工() {
        when(roleMapper.selectById("nope")).thenReturn(null);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.pageUsers("nope", new RoleUserPageDTO()));

        assertEquals("角色不存在", ex.getMessage());
        verify(employeeMapper, never()).selectPageByRole(any(), any(), any());
    }

    @Test
    void 已删除的角色也报不存在() {
        when(roleMapper.selectById("r9")).thenReturn(role("r9", -1, "2026-12-01 10:00:00"));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.pageUsers("r9", new RoleUserPageDTO()));

        assertEquals("角色不存在", ex.getMessage());
    }

    @Test
    void keyword过滤生效但total仍是角色总数() {
        when(roleMapper.selectById("r5")).thenReturn(role("r5", 1, null));
        stubMapperPage(vo("e1", "u1", "EMP0001", "赵乾程"));
        when(userRoleMapper.selectCount(any())).thenReturn(125L);

        RoleUserPageDTO dto = new RoleUserPageDTO();
        dto.setKeyword("  乾程  ");
        var result = service.pageUsers("r5", dto);

        assertEquals(1, result.getRecords().size());
        assertEquals(125L, result.getTotal(), "keyword 只过滤记录，不改 total");
        assertEquals("乾程", capturedKeyword(), "keyword 去空白后下传");
    }

    @Test
    void 空白keyword按不过滤处理() {
        when(roleMapper.selectById("r5")).thenReturn(role("r5", 1, null));
        stubMapperPage();
        when(userRoleMapper.selectCount(any())).thenReturn(0L);

        RoleUserPageDTO dto = new RoleUserPageDTO();
        dto.setKeyword("   ");
        service.pageUsers("r5", dto);

        assertNull(capturedKeyword(), "空白 keyword 转成 null，避免 SQL 里 %  %");
    }

    @Test
    void pageSize超过上限被截到500() {
        when(roleMapper.selectById("r5")).thenReturn(role("r5", 1, null));
        stubMapperPage();
        when(userRoleMapper.selectCount(any())).thenReturn(0L);

        RoleUserPageDTO dto = new RoleUserPageDTO();
        dto.setPageSize(9999);
        service.pageUsers("r5", dto);

        assertEquals(500L, capturedPage().getSize());
    }

    @Test
    void pageSize缺省200() {
        when(roleMapper.selectById("r5")).thenReturn(role("r5", 1, null));
        stubMapperPage();
        when(userRoleMapper.selectCount(any())).thenReturn(0L);

        // 不传 dto
        service.pageUsers("r5", null);

        assertEquals(200L, capturedPage().getSize());
        assertEquals(1L, capturedPage().getCurrent());
    }

    @Test
    void pageSize与page非法值回落() {
        when(roleMapper.selectById("r5")).thenReturn(role("r5", 1, null));
        stubMapperPage();
        when(userRoleMapper.selectCount(any())).thenReturn(0L);

        RoleUserPageDTO dto = new RoleUserPageDTO();
        dto.setPageSize(0);
        dto.setPage(-3);
        service.pageUsers("r5", dto);

        assertEquals(1L, capturedPage().getSize());
        assertEquals(1L, capturedPage().getCurrent(), "page <= 0 回落第 1 页");
    }

    // ==================== helpers ====================

    private void stubMapperPage(EmployeeVO... records) {
        Page<EmployeeVO> page = new Page<>(1, 200);
        page.setRecords(List.of(records));
        when(employeeMapper.selectPageByRole(any(), any(), any())).thenReturn(page);
    }

    @SuppressWarnings("unchecked")
    private Page<EmployeeVO> capturedPage() {
        ArgumentCaptor<Page> captor = ArgumentCaptor.forClass(Page.class);
        verify(employeeMapper, org.mockito.Mockito.atLeastOnce())
                .selectPageByRole(captor.capture(), any(), any());
        return captor.getValue();
    }

    private String capturedKeyword() {
        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        verify(employeeMapper, org.mockito.Mockito.atLeastOnce())
                .selectPageByRole(any(), any(), captor.capture());
        return captor.getValue();
    }

    private static SysRole role(String id, Integer status, String deletedAt) {
        SysRole role = new SysRole();
        role.setId(id);
        role.setCode("code-" + id);
        role.setName("角色-" + id);
        role.setStatus(status);
        role.setDeletedAt(deletedAt);
        return role;
    }

    private static EmployeeVO vo(String id, String userId, String no, String name) {
        EmployeeVO vo = new EmployeeVO();
        vo.setId(id);
        vo.setUserId(userId);
        vo.setEmployeeNo(no);
        vo.setRealName(name);
        vo.setDepartmentName("人事组");
        vo.setPosition("组长");
        vo.setStatus(1);
        return vo;
    }
}
