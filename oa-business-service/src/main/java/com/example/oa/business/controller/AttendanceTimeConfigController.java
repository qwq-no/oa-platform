package com.example.oa.business.controller;

import com.example.oa.business.pojo.entity.AttendanceTimeConfig;
import com.example.oa.business.service.AttendanceTimeConfigService;
import com.example.oa.common.annotation.RequirePermission;
import com.example.oa.common.result.Result;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.concurrent.Callable;

@RestController
@RequestMapping("/attendance")
public class AttendanceTimeConfigController {

    private final AttendanceTimeConfigService service;

    public AttendanceTimeConfigController(AttendanceTimeConfigService service) {
        this.service = service;
    }

    @GetMapping("/time-configs")
    @RequirePermission("attendance:config")
    public Callable<Result<List<AttendanceTimeConfig>>> list() {
        return () -> Result.success(service.listAll());
    }

    @PostMapping("/time-configs")
    @RequirePermission("attendance:config")
    public Callable<Result<Void>> create(@RequestBody AttendanceTimeConfig config) {
        return () -> {
            service.create(config);
            return Result.success(null);
        };
    }

    @PutMapping("/time-configs/{id}")
    @RequirePermission("attendance:config")
    public Callable<Result<Void>> update(@PathVariable String id, @RequestBody AttendanceTimeConfig config) {
        return () -> {
            service.update(id, config);
            return Result.success(null);
        };
    }

    @PutMapping("/time-configs/{id}/disable")
    @RequirePermission("attendance:config")
    public Callable<Result<Void>> disable(@PathVariable String id) {
        return () -> {
            service.disable(id);
            return Result.success(null);
        };
    }

    @PutMapping("/time-configs/{id}/restore")
    @RequirePermission("attendance:config")
    public Callable<Result<Void>> restore(@PathVariable String id) {
        return () -> {
            service.restore(id);
            return Result.success(null);
        };
    }

    @DeleteMapping("/time-configs/{id}")
    @RequirePermission("attendance:config")
    public Callable<Result<Void>> delete(@PathVariable String id) {
        return () -> {
            service.delete(id);
            return Result.success(null);
        };
    }
}
