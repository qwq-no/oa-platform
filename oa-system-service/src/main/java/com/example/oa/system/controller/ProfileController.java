package com.example.oa.system.controller;

import com.example.oa.common.annotation.OperationLog;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.result.Result;
import com.example.oa.system.pojo.dto.PasswordChangeDTO;
import com.example.oa.system.pojo.dto.ProfileUpdateDTO;
import com.example.oa.system.pojo.vo.EmployeeVO;
import com.example.oa.system.service.ProfileService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 个人中心 — 员工自助查看/修改个人信息、修改密码（HTTP 层，逻辑在 {@link ProfileService}）。
 */
@RestController
@RequestMapping("/profile")
@RequiredArgsConstructor
public class ProfileController {

    private final ProfileService profileService;

    @GetMapping
    public Result<EmployeeVO> profile(HttpServletRequest request) {
        return Result.success(profileService.profile(userId(request)));
    }

    @PutMapping
    @OperationLog(module = "profile", action = "update", needIp = true, detail = "修改个人信息")
    public Result<Void> update(HttpServletRequest request, @RequestBody ProfileUpdateDTO dto) {
        profileService.update(userId(request), dto);
        return Result.success();
    }

    @PutMapping("/password")
    @OperationLog(module = "profile", action = "change-password", needIp = true, detail = "修改登录密码")
    public Result<Void> changePassword(HttpServletRequest request, @RequestBody PasswordChangeDTO dto) {
        profileService.changePassword(userId(request), dto);
        return Result.success();
    }

    /** JWT 过滤器放进 request 的 userId；没有就是没登录 */
    private String userId(HttpServletRequest request) {
        String userId = (String) request.getAttribute("userId");
        if (userId == null || userId.isBlank()) {
            throw new BusinessException("未登录");
        }
        return userId;
    }
}
