package com.example.oa.system.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import com.example.oa.common.utils.JwtUtil;
import com.example.oa.system.mapper.EmployeeMapper;
import com.example.oa.system.mapper.MenuMapper;
import com.example.oa.system.mapper.RoleMapper;
import com.example.oa.system.mapper.SysRoleMenuMapper;
import com.example.oa.system.mapper.SysUserRoleMapper;
import com.example.oa.system.mapper.UserMapper;
import com.example.oa.system.pojo.dto.LoginDTO;
import com.example.oa.system.pojo.entity.SysEmployee;
import com.example.oa.system.pojo.entity.SysUser;
import com.example.oa.system.service.RefreshTokenService;

@ExtendWith(MockitoExtension.class)
class AuthServiceImplTest {
    @Mock private UserMapper userMapper;
    @Mock private EmployeeMapper employeeMapper;
    @Mock private SysUserRoleMapper userRoleMapper;
    @Mock private RoleMapper roleMapper;
    @Mock private SysRoleMenuMapper roleMenuMapper;
    @Mock private MenuMapper menuMapper;
    @Mock private RefreshTokenService refreshTokenService;
    @Mock private JwtUtil jwtUtil;
    @InjectMocks private AuthServiceImpl service;

    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    @Test
    @SuppressWarnings("unchecked")
    void login_shouldReturnEmployeeDepartmentIdInUser() {
        stubCommonLogin();
        SysEmployee employee = new SysEmployee();
        employee.setId("e5");
        employee.setUserId("u5");
        employee.setRealName("孙丽华");
        employee.setDepartmentId("d4");
        when(employeeMapper.selectOne(any())).thenReturn(employee);

        Map<String, Object> result = service.login(new LoginDTO("EMP0005", "123456"), "test", "127.0.0.1");

        Map<String, Object> user = (Map<String, Object>) result.get("user");
        assertEquals("d4", user.get("departmentId"));
        assertEquals("EMP0005", user.get("username"));
        assertEquals("孙丽华", user.get("realName"));
        assertEquals(List.of(), user.get("roles"));
        assertEquals(List.of(), user.get("permissions"));
        assertEquals(1, user.get("scope"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void login_shouldReturnNullDepartmentId_whenEmployeeNotFound() {
        stubCommonLogin();
        when(employeeMapper.selectOne(any())).thenReturn(null);

        Map<String, Object> result = service.login(new LoginDTO("EMP0005", "123456"), "test", "127.0.0.1");

        Map<String, Object> user = (Map<String, Object>) result.get("user");
        assertTrue(user.containsKey("departmentId"));
        assertNull(user.get("departmentId"));
        assertEquals("EMP0005", user.get("realName"));
        assertEquals("EMP0005", user.get("username"));
        verify(employeeMapper).selectOne(any());
    }

    private SysUser stubCommonLogin() {
        SysUser account = new SysUser();
        account.setId("u5");
        account.setUsername("EMP0005");
        account.setPasswordHash(passwordEncoder.encode("123456"));
        account.setFailedLoginCount(0);
        when(userMapper.selectOne(any())).thenReturn(account);
        when(userRoleMapper.selectList(any())).thenReturn(List.of());
        when(refreshTokenService.createAndSaveRefreshToken(any(), any(), any())).thenReturn("refresh");
        when(jwtUtil.generateToken(anyMap())).thenReturn("jwt");
        return account;
    }
}
