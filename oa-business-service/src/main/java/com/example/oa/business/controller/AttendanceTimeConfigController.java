package com.example.oa.business.controller;

import com.example.oa.business.pojo.entity.AttendanceTimeConfig;
import com.example.oa.business.service.AttendanceTimeConfigService;
import com.example.oa.common.annotation.OperationLog;
import com.example.oa.common.annotation.RequirePermission;
import com.example.oa.common.result.Result;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/attendance")
public class AttendanceTimeConfigController {

    private final AttendanceTimeConfigService service;

    public AttendanceTimeConfigController(AttendanceTimeConfigService service) {
        this.service = service;
    }

    @GetMapping("/time-configs")
    @RequirePermission("attendance:config")
    public Result<List<AttendanceTimeConfig>> list() {
        return Result.success(service.listAll());
    }

    @PostMapping("/time-configs")
    @RequirePermission("attendance:config")
    @OperationLog(module = "attendance", action = "config-create", needIp = true, detail = "新增考勤时段 #{#p0.label}")
    public Result<Void> create(@RequestBody AttendanceTimeConfig config) {
        service.create(config);
        return Result.success();
    }

    @PutMapping("/time-configs/{id}")
    @RequirePermission("attendance:config")
    @OperationLog(module = "attendance", action = "config-update", detail = "编辑考勤时段", businessId = "#p0")
    public Result<Void> update(@PathVariable String id, @RequestBody AttendanceTimeConfig config) {
        service.update(id, config);
        return Result.success();
    }

    @PutMapping("/time-configs/{id}/disable")
    @RequirePermission("attendance:config")
    @OperationLog(module = "attendance", action = "config-disable", needIp = true,
            detail = "停用考勤时段", businessId = "#p0")
    public Result<Void> disable(@PathVariable String id) {
        service.disable(id);
        return Result.success();
    }

    @PutMapping("/time-configs/{id}/restore")
    @RequirePermission("attendance:config")
    @OperationLog(module = "attendance", action = "config-restore", needIp = true,
            detail = "恢复考勤时段", businessId = "#p0")
    public Result<Void> restore(@PathVariable String id) {
        service.restore(id);
        return Result.success();
    }

    @DeleteMapping("/time-configs/{id}")
    @RequirePermission("attendance:config")
    @OperationLog(module = "attendance", action = "config-delete", needIp = true,
            detail = "删除考勤时段", businessId = "#p0")
    public Result<Void> delete(@PathVariable String id) {
        service.delete(id);
        return Result.success();
    }
}
