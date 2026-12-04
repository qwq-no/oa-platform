package com.example.oa.system.service;

import com.example.oa.common.exception.BusinessException;
import com.example.oa.system.mapper.EmployeeMapper;
import com.example.oa.system.mapper.UserMapper;
import com.example.oa.system.pojo.dto.PasswordChangeDTO;
import com.example.oa.system.pojo.dto.ProfileUpdateDTO;
import com.example.oa.system.pojo.entity.SysEmployee;
import com.example.oa.system.pojo.entity.SysUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 个人中心：只改自助字段、改密码要先验旧密码。
 * <p>
 * 原来的实现在 Controller 里（B10 收编到 {@link ProfileService}），system 模块此前没有这组测试。
 */
class ProfileServiceTest {

    private EmployeeService employeeService;
    private EmployeeMapper employeeMapper;
    private UserMapper userMapper;
    private ProfileService service;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    @BeforeEach
    void setUp() {
        employeeService = Mockito.mock(EmployeeService.class);
        employeeMapper = Mockito.mock(EmployeeMapper.class);
        userMapper = Mockito.mock(UserMapper.class);
        service = new ProfileService(employeeService, employeeMapper, userMapper);

        SysEmployee emp = new SysEmployee();
        emp.setId("E1");
        emp.setPhone("000");
        emp.setEmail("old@example.com");
        when(employeeMapper.selectOne(any())).thenReturn(emp);
        when(employeeMapper.selectById("E1")).thenReturn(emp);
    }

    @Test
    void 改资料只写电话邮箱与更新时间() {
        ProfileUpdateDTO dto = new ProfileUpdateDTO();
        dto.setPhone("13800000000");
        dto.setEmail("new@example.com");

        service.update("u1", dto);

        ArgumentCaptor<SysEmployee> captor = ArgumentCaptor.forClass(SysEmployee.class);
        verify(employeeMapper).updateById(captor.capture());
        SysEmployee saved = captor.getValue();
        assertThat(saved.getId()).isEqualTo("E1");
        assertThat(saved.getPhone()).isEqualTo("13800000000");
        assertThat(saved.getEmail()).isEqualTo("new@example.com");
        assertThat(saved.getUpdatedAt()).isNotBlank();
    }

    @Test
    void 改密码成功后旧密码失效新密码可用() {
        SysUser user = new SysUser();
        user.setId("u1");
        user.setPasswordHash(encoder.encode("old-pass"));
        when(userMapper.selectById("u1")).thenReturn(user);

        PasswordChangeDTO dto = new PasswordChangeDTO();
        dto.setOldPassword("old-pass");
        dto.setNewPassword("new-pass");
        service.changePassword("u1", dto);

        ArgumentCaptor<SysUser> captor = ArgumentCaptor.forClass(SysUser.class);
        verify(userMapper).updateById(captor.capture());
        SysUser saved = captor.getValue();
        assertThat(encoder.matches("new-pass", saved.getPasswordHash())).isTrue();
        assertThat(encoder.matches("old-pass", saved.getPasswordHash())).isFalse();
        assertThat(saved.getPasswordChangedAt()).isNotBlank();
    }

    @Test
    void 旧密码不对时拒绝且不写库() {
        SysUser user = new SysUser();
        user.setId("u1");
        user.setPasswordHash(encoder.encode("right-pass"));
        when(userMapper.selectById("u1")).thenReturn(user);
        String before = user.getPasswordHash();

        PasswordChangeDTO dto = new PasswordChangeDTO();
        dto.setOldPassword("wrong-pass");
        dto.setNewPassword("new-pass");

        assertThatThrownBy(() -> service.changePassword("u1", dto))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("原密码错误");
        verify(userMapper, never()).updateById(any(SysUser.class));
        assertThat(user.getPasswordHash()).isEqualTo(before);
    }

    @Test
    void 账号没绑员工档案时拒绝() {
        when(employeeMapper.selectOne(any())).thenReturn(null);

        ProfileUpdateDTO dto = new ProfileUpdateDTO();
        dto.setPhone("1");

        assertThatThrownBy(() -> service.update("u404", dto))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("未关联员工档案");
        verify(employeeMapper, never()).updateById(any(SysEmployee.class));
    }
}
