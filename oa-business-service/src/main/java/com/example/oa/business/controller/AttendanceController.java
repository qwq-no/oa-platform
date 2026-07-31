package com.example.oa.business.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.example.oa.business.context.UserContext;
import com.example.oa.business.service.AttendanceService;
import com.example.oa.common.result.Result;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.concurrent.Callable;

@RestController
@RequestMapping("/attendance")
public class AttendanceController {

    private final AttendanceService attendanceService;

    public AttendanceController(AttendanceService attendanceService) {
        this.attendanceService = attendanceService;
    }

    @PostMapping("/check-in")
    public Callable<Result<Map<String, Object>>> checkIn(HttpServletRequest request) {
        return () -> {
            String employeeId = request.getHeader("X-Employee-Id");
            if (employeeId == null || employeeId.isBlank()) {
                employeeId = (String) request.getAttribute("employeeId");
            }
            String ip = getClientIp(request);
            return Result.success(attendanceService.checkIn(employeeId, ip));
        };
    }

    @GetMapping("/today")
    public Callable<Result<Map<String, Object>>> today(HttpServletRequest request) {
        return () -> {
            String employeeId = getEmployeeId(request);
            return Result.success(attendanceService.today(employeeId));
        };
    }

    @GetMapping("/records")
    public Callable<Result<IPage<Map<String, Object>>>> records(
            HttpServletRequest request,
            @RequestParam(required = false, defaultValue = "") String yearMonth,
            @RequestParam(required = false) String deptId,
            @RequestParam(required = false) String checkInType,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize) {
        return () -> {
            String employeeId = getEmployeeId(request);
            int scope = getScope(request);
            return Result.success(attendanceService.records(scope, employeeId, deptId,
                    checkInType, yearMonth, page, pageSize));
        };
    }

    private String getEmployeeId(HttpServletRequest request) {
        String eid = request.getHeader("X-Employee-Id");
        if (eid == null || eid.isBlank()) {
            eid = (String) request.getAttribute("employeeId");
        }
        return eid;
    }

    private int getScope(HttpServletRequest request) {
        String s = request.getHeader("X-User-Scope");
        if (s == null || s.isBlank()) {
            Object attr = request.getAttribute("scope");
            if (attr != null) {
                s = attr.toString();
            }
        }
        if (s == null || s.isBlank()) return 1;
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return 1;
        }
    }

    /** 获取客户端真实 IP（优先从代理头获取） */
    private String getClientIp(HttpServletRequest request) {
        String ip = request.getHeader("X-Forwarded-For");
        if (ip != null && !ip.isBlank() && !"unknown".equalsIgnoreCase(ip)) {
            // 多级代理时取第一个
            int idx = ip.indexOf(',');
            if (idx > 0) ip = ip.substring(0, idx).trim();
            return ip;
        }
        ip = request.getHeader("X-Real-IP");
        if (ip != null && !ip.isBlank() && !"unknown".equalsIgnoreCase(ip)) {
            return ip;
        }
        return request.getRemoteAddr();
    }
}
