package com.example.oa.system.controller;

import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.result.Result;
import com.example.oa.system.mapper.EmployeeMapper;
import com.example.oa.system.mapper.UserMapper;
import com.example.oa.system.pojo.dto.PasswordChangeDTO;
import com.example.oa.system.pojo.dto.ProfileUpdateDTO;
import com.example.oa.system.pojo.entity.SysEmployee;
import com.example.oa.system.pojo.entity.SysUser;
import com.example.oa.system.pojo.vo.EmployeeVO;
import com.example.oa.system.service.EmployeeService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Callable;

/**
 * 个人中心 — 员工自助查看/修改个人信息、修改密码。
 */
@RestController
@RequestMapping("/profile")
public class ProfileController {

    private static final DateTimeFormatter DB_DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final EmployeeService employeeService;
    private final EmployeeMapper employeeMapper;
    private final UserMapper userMapper;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public ProfileController(EmployeeService employeeService, EmployeeMapper employeeMapper,
                             UserMapper userMapper) {
        this.employeeService = employeeService;
        this.employeeMapper = employeeMapper;
        this.userMapper = userMapper;
    }

    @GetMapping
    public Callable<Result<EmployeeVO>> profile(HttpServletRequest request) {
        return () -> {
            String employeeId = getEmployeeId(request);
            return Result.success(employeeService.getById(employeeId));
        };
    }

    @PutMapping
    public Callable<Result<Void>> update(HttpServletRequest request, @RequestBody ProfileUpdateDTO dto) {
        return () -> {
            String employeeId = getEmployeeId(request);
            SysEmployee emp = employeeMapper.selectById(employeeId);
            if (emp == null) throw new BusinessException("员工档案不存在");

            String now = LocalDateTime.now().format(DB_DT);

            // 仅允许修改自助字段
            if (dto.getPhone() != null) emp.setPhone(dto.getPhone());
            if (dto.getEmail() != null) emp.setEmail(dto.getEmail());
            emp.setUpdatedAt(now);
            employeeMapper.updateById(emp);

            return Result.success();
        };
    }

    @PutMapping("/password")
    public Callable<Result<Void>> changePassword(HttpServletRequest request, @RequestBody PasswordChangeDTO dto) {
        return () -> {
            String userId = (String) request.getAttribute("userId");
            if (userId == null || userId.isBlank()) throw new BusinessException("未登录");

            SysUser user = userMapper.selectById(userId);
            if (user == null) throw new BusinessException("用户不存在");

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

            return Result.success();
        };
    }

    /**
     * 从 Header/JWT 中的 userId 反向查 EmployeeId。
     */
    private String getEmployeeId(HttpServletRequest request) {
        String userId = (String) request.getAttribute("userId");
        if (userId == null || userId.isBlank()) throw new BusinessException("未登录");

        SysEmployee emp = employeeMapper.selectOne(
                new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<SysEmployee>()
                        .eq("user_id", userId));
        if (emp == null) throw new BusinessException("未关联员工档案");
        return emp.getId();
    }
}
