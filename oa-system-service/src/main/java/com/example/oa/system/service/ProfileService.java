package com.example.oa.system.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.system.mapper.EmployeeMapper;
import com.example.oa.system.mapper.UserMapper;
import com.example.oa.system.pojo.dto.PasswordChangeDTO;
import com.example.oa.system.pojo.dto.ProfileUpdateDTO;
import com.example.oa.system.pojo.entity.SysEmployee;
import com.example.oa.system.pojo.entity.SysUser;
import com.example.oa.system.pojo.vo.EmployeeVO;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 个人中心：员工自助查看/修改个人信息、修改密码。
 * <p>
 * 只做三件事：按 userId 反查员工、写自助字段、改密码。
 * 管理员的员工增删改仍在 {@link EmployeeService}，这里不重复。
 */
@Service
@RequiredArgsConstructor
public class ProfileService {

    private static final DateTimeFormatter DB_DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final EmployeeService employeeService;
    private final EmployeeMapper employeeMapper;
    private final UserMapper userMapper;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public EmployeeVO profile(String userId) {
        return employeeService.getById(employeeIdOf(userId));
    }

    public void update(String userId, ProfileUpdateDTO dto) {
        SysEmployee emp = employeeMapper.selectById(employeeIdOf(userId));
        if (emp == null) {
            throw new BusinessException("员工档案不存在");
        }

        // 仅允许修改自助字段
        if (dto.getPhone() != null) {
            emp.setPhone(dto.getPhone());
        }
        if (dto.getEmail() != null) {
            emp.setEmail(dto.getEmail());
        }
        emp.setUpdatedAt(LocalDateTime.now().format(DB_DT));
        employeeMapper.updateById(emp);
    }

    public void changePassword(String userId, PasswordChangeDTO dto) {
        SysUser user = userMapper.selectById(requireUserId(userId));
        if (user == null) {
            throw new BusinessException("用户不存在");
        }
        if (dto.getOldPassword() == null || dto.getNewPassword() == null) {
            throw new BusinessException("密码不能为空");
        }
        if (!passwordEncoder.matches(dto.getOldPassword(), user.getPasswordHash())) {
            throw new BusinessException("原密码错误");
        }

        String now = LocalDateTime.now().format(DB_DT);
        user.setPasswordHash(passwordEncoder.encode(dto.getNewPassword()));
        user.setPasswordChangedAt(now);
        user.setUpdatedAt(now);
        userMapper.updateById(user);
    }

    /** 从 JWT 里的 userId 反向查 employeeId；查不到说明账号没绑员工档案 */
    private String employeeIdOf(String userId) {
        SysEmployee emp = employeeMapper.selectOne(new QueryWrapper<SysEmployee>()
                .eq("user_id", requireUserId(userId)));
        if (emp == null) {
            throw new BusinessException("未关联员工档案");
        }
        return emp.getId();
    }

    private String requireUserId(String userId) {
        if (userId == null || userId.isBlank()) {
            throw new BusinessException("未登录");
        }
        return userId;
    }
}
