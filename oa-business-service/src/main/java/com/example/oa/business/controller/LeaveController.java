package com.example.oa.business.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.example.oa.business.pojo.dto.LeaveApplyDTO;
import com.example.oa.business.pojo.dto.LeaveApproveDTO;
import com.example.oa.business.pojo.entity.LeaveRequest;
import com.example.oa.business.service.LeaveService;
import com.example.oa.common.annotation.OperationLog;
import com.example.oa.common.result.Result;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/leaves")
public class LeaveController {

    private final LeaveService leaveService;

    public LeaveController(LeaveService leaveService) {
        this.leaveService = leaveService;
    }

    @PostMapping
    @OperationLog(module = "leave", action = "apply", needIp = false,
            detail = "申请#{#p1.leaveType}：#{#p1.startDate}~#{#p1.endDate}")
    public Result<Void> apply(HttpServletRequest request, @RequestBody LeaveApplyDTO dto) {
        leaveService.apply(getEmployeeId(request), dto);
        return Result.success();
    }

    @GetMapping("/my")
    public Result<IPage<LeaveRequest>> myList(
            HttpServletRequest request,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize) {
        return Result.success(leaveService.myList(getEmployeeId(request), status, page, pageSize));
    }

    @GetMapping("/pending")
    public Result<IPage<LeaveRequest>> pendingList(
            HttpServletRequest request,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize) {
        return Result.success(leaveService.pendingList(getEmployeeId(request), page, pageSize));
    }

    @PutMapping("/{id}/approve")
    @OperationLog(module = "leave", action = "approve", needIp = true,
            detail = "审批请假单", businessId = "#p1")
    public Result<Void> approve(
            HttpServletRequest request,
            @PathVariable String id,
            @RequestBody LeaveApproveDTO dto) {
        leaveService.approve(id, getEmployeeId(request), dto);
        return Result.success();
    }

    @GetMapping("/approved")
    public Result<IPage<Map<String, Object>>> approvedList(
            HttpServletRequest request,
            @RequestParam(required = false) String month,
            @RequestParam(required = false) String leaveType,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize) {
        String employeeId = getEmployeeId(request);
        int scope = getScope(request);
        return Result.success(leaveService.approvedList(scope, employeeId, month, leaveType, page, pageSize));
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
}
