package com.example.oa.system.service.impl;

import com.example.oa.system.mapper.EmployeeMapper;
import com.example.oa.system.mapper.MenuMapper;
import com.example.oa.system.mapper.RoleMapper;
import com.example.oa.system.mapper.SysRoleMenuMapper;
import com.example.oa.system.mapper.SysUserRoleMapper;
import com.example.oa.system.pojo.entity.SysRole;
import com.example.oa.system.pojo.entity.SysUserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** B64：按角色 code 取成员 userId（档案到期提醒的兜底收件人）。 */
class RoleServiceImplUserIdsTest {

    private RoleMapper roleMapper;
    private SysUserRoleMapper userRoleMapper;
    private RoleServiceImpl service;

    @BeforeEach
    void setUp() {
        roleMapper = mock(RoleMapper.class);
        userRoleMapper = mock(SysUserRoleMapper.class);
        service = new RoleServiceImpl(roleMapper, mock(SysRoleMenuMapper.class),
                userRoleMapper, mock(MenuMapper.class), mock(EmployeeMapper.class));
    }

    @Test
    void 按code返回去重后的成员userId() {
        SysRole role = new SysRole();
        role.setId("r1");
        role.setCode("admin");
        when(roleMapper.selectOne(any())).thenReturn(role);
        when(userRoleMapper.selectList(any())).thenReturn(List.of(
                userRole("u1"), userRole("u1"), userRole("u2"), userRole(null)));

        List<String> ids = service.getUserIdsByRoleCode(" admin ");

        assertEquals(List.of("u1", "u2"), ids);
    }

    @Test
    void 角色不存在时返回空表() {
        when(roleMapper.selectOne(any())).thenReturn(null);

        assertTrue(service.getUserIdsByRoleCode("nobody").isEmpty());
    }

    @Test
    void 空code直接返回空表() {
        assertTrue(service.getUserIdsByRoleCode("  ").isEmpty());
    }

    private static SysUserRole userRole(String userId) {
        SysUserRole ur = new SysUserRole();
        ur.setId("x-" + userId);
        ur.setUserId(userId);
        ur.setRoleId("r1");
        return ur;
    }
}
