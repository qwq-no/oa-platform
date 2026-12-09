package com.example.oa.business.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.example.oa.common.annotation.OperationLog;
import com.example.oa.business.service.AttendanceService;
import com.example.oa.common.result.Result;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/attendance")
public class AttendanceController {

    private final AttendanceService attendanceService;

    public AttendanceController(AttendanceService attendanceService) {
        this.attendanceService = attendanceService;
    }

    @PostMapping("/check-in")
    @OperationLog(module = "attendance", action = "check-in", needIp = false, detail = "打卡")
    public Result<Map<String, Object>> checkIn(HttpServletRequest request) {
        String employeeId = getEmployeeId(request);
        String ip = getClientIp(request);
        return Result.success(attendanceService.checkIn(employeeId, ip));
    }

    @GetMapping("/today")
    public Result<Map<String, Object>> today(HttpServletRequest request) {
        String employeeId = getEmployeeId(request);
        return Result.success(attendanceService.today(employeeId));
    }

    @GetMapping("/records")
    public Result<IPage<Map<String, Object>>> records(
            HttpServletRequest request,
            @RequestParam(required = false, defaultValue = "") String yearMonth,
            @RequestParam(required = false) String deptId,
            @RequestParam(required = false) String checkInType,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize) {
        String employeeId = getEmployeeId(request);
        int scope = getScope(request);
        return Result.success(attendanceService.records(scope, employeeId, deptId,
                checkInType, yearMonth, page, pageSize));
    }

    /** 月度统计（缺勤已扣除已批准请假，B61）。 */
    @GetMapping("/monthly")
    public Result<Map<String, Object>> monthly(
            HttpServletRequest request,
            @RequestParam(required = false) String employeeId,
            @RequestParam(required = false) String month) {
        String selfId = getEmployeeId(request);
        return Result.success(attendanceService.monthly(getScope(request), selfId, employeeId, month));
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
