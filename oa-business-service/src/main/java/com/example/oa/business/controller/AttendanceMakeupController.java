package com.example.oa.business.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.example.oa.business.pojo.dto.AttendanceMakeupApplyDTO;
import com.example.oa.business.pojo.dto.AttendanceMakeupApproveDTO;
import com.example.oa.business.pojo.dto.AttendanceMakeupScanDTO;
import com.example.oa.business.service.AttendanceMakeupService;
import com.example.oa.common.annotation.OperationLog;
import com.example.oa.common.annotation.RequirePermission;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.result.Result;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 考勤补卡（B62）：扫描提醒、员工发起/撤销、直属上级审批。
 */
@RestController
@RequestMapping("/attendance/makeup")
public class AttendanceMakeupController {

    private final AttendanceMakeupService makeupService;

    public AttendanceMakeupController(AttendanceMakeupService makeupService) {
        this.makeupService = makeupService;
    }

    /** 缺卡扫描：只发提醒，不建单；month 为空扫上月，employeeIds 为空扫全员。 */
    @PostMapping("/scan")
    @RequirePermission("attendance:config")
    @OperationLog(module = "attendance", action = "makeup-scan", needIp = false, detail = "扫描缺卡并提醒")
    public Result<Map<String, Object>> scan(HttpServletRequest request,
                                            @RequestBody(required = false) AttendanceMakeupScanDTO dto) {
        return Result.success(makeupService.scan(dto, getEmployeeId(request)));
    }

    /** 员工发起补卡，返回新单 id。 */
    @PostMapping
    @RequirePermission("attendance:makeup")
    @OperationLog(module = "attendance", action = "makeup-apply", needIp = false,
            detail = "补卡#{#p1.checkDate}(#{#p1.checkType})")
    public Result<String> apply(HttpServletRequest request, @RequestBody AttendanceMakeupApplyDTO dto) {
        return Result.success(makeupService.apply(getEmployeeId(request), dto));
    }

    @GetMapping("/my")
    @RequirePermission("attendance:makeup")
    public Result<IPage<Map<String, Object>>> myList(
            HttpServletRequest request,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize) {
        return Result.success(makeupService.myList(getEmployeeId(request), status, page, pageSize));
    }

    /** 待我审批（直属下属的 pending）。 */
    @GetMapping("/pending")
    @RequirePermission("attendance:makeup:approve")
    public Result<IPage<Map<String, Object>>> pendingList(
            HttpServletRequest request,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize) {
        return Result.success(makeupService.pendingList(getEmployeeId(request), page, pageSize));
    }

    @PutMapping("/{id}/approve")
    @RequirePermission("attendance:makeup:approve")
    @OperationLog(module = "attendance", action = "makeup-approve", needIp = true,
            detail = "审批补卡单", businessId = "#p1")
    public Result<Void> approve(HttpServletRequest request,
                                @PathVariable String id,
                                @RequestBody AttendanceMakeupApproveDTO dto) {
        makeupService.approve(id, getEmployeeId(request), getRoles(request), dto);
        return Result.success();
    }

    @PutMapping("/{id}/cancel")
    @RequirePermission("attendance:makeup")
    @OperationLog(module = "attendance", action = "makeup-cancel", needIp = false,
            detail = "撤销补卡单", businessId = "#p1")
    public Result<Void> cancel(HttpServletRequest request,
                               @PathVariable String id,
                               @RequestBody(required = false) Map<String, String> body) {
        String reason = body == null ? null : body.get("reason");
        makeupService.cancel(id, getEmployeeId(request), getRoles(request), reason);
        return Result.success();
    }

    /** 可补卡清单（B90）：近 days 天缺哪种卡，给申请弹窗选日期用；只读。 */
    @GetMapping("/candidates")
    @RequirePermission("attendance:makeup")
    public Result<Map<String, Object>> candidates(
            HttpServletRequest request,
            @RequestParam(required = false) String days) {
        return Result.success(makeupService.candidates(getEmployeeId(request), parseDays(days)));
    }

    /** days 手写解析：参数写错时给一句人话，而不是 500。 */
    private static Integer parseDays(String days) {
        if (days == null || days.isBlank()) {
            return null;
        }
        try {
            return Integer.valueOf(days.trim());
        } catch (NumberFormatException e) {
            throw new BusinessException("days 必须是 1-90 的整数");
        }
    }

    private String getEmployeeId(HttpServletRequest request) {
        String eid = request.getHeader("X-Employee-Id");
        if (eid == null || eid.isBlank()) {
            eid = (String) request.getAttribute("employeeId");
        }
        return eid;
    }

    private String getRoles(HttpServletRequest request) {
        String roles = request.getHeader("X-User-Roles");
        if (roles == null || roles.isBlank()) {
            Object attr = request.getAttribute("roles");
            roles = attr == null ? null : attr.toString();
        }
        return roles;
    }
}
