package com.example.oa.system.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.example.oa.common.annotation.RequirePermission;
import com.example.oa.common.result.Result;
import com.example.oa.system.pojo.dto.EmployeePageDTO;
import com.example.oa.system.pojo.dto.EmployeeSaveDTO;
import com.example.oa.system.pojo.vo.EmployeeVO;
import com.example.oa.system.service.EmployeeService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@RestController
@RequestMapping("/employees")
public class EmployeeController {

    private final EmployeeService employeeService;

    public EmployeeController(EmployeeService employeeService) {
        this.employeeService = employeeService;
    }

    @GetMapping
    @RequirePermission("employee:list")
    public Callable<Result<IPage<EmployeeVO>>> page(EmployeePageDTO dto) {
        log.info("Received request to list employees with parameters: {}", dto);
        return () -> Result.success(employeeService.page(dto));
    }

    @GetMapping("/{id}")
    @RequirePermission("employee:list")
    public Callable<Result<EmployeeVO>> getById(@PathVariable String id) {
        return () -> Result.success(employeeService.getById(id));
    }

    @PostMapping
    @RequirePermission("employee:list")
    public Callable<Result<Map<String, String>>> create(@RequestBody EmployeeSaveDTO dto) {
        return () -> Result.success(employeeService.create(dto));
    }

    @PutMapping("/{id}")
    @RequirePermission("employee:list")
    public Callable<Result<Void>> update(@PathVariable String id, @RequestBody EmployeeSaveDTO dto) {
        return () -> {
            employeeService.update(id, dto);
            return Result.success();
        };
    }

    @DeleteMapping("/{id}")
    @RequirePermission("employee:list")
    public Callable<Result<Void>> delete(@PathVariable String id) {
        return () -> {
            employeeService.delete(id);
            return Result.success();
        };
    }

    @GetMapping("/subordinates")
    @RequirePermission("notification:publish")
    public Callable<Result<List<EmployeeVO>>> getSubordinates(HttpServletRequest request) {
        return () -> {
            String employeeId = request.getHeader("X-Employee-Id");
            if (employeeId == null || employeeId.isBlank()) {
                employeeId = (String) request.getAttribute("employeeId");
            }
            if (employeeId == null || employeeId.isBlank()) {
                return Result.success(List.of());
            }
            return Result.success(employeeService.getSubordinateTree(employeeId));
        };
    }
}
