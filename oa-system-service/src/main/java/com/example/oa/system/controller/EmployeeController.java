package com.example.oa.system.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.example.oa.common.annotation.OperationLog;
import com.example.oa.common.annotation.RequirePermission;
import com.example.oa.common.result.Result;
import com.example.oa.system.pojo.dto.EmployeePageDTO;
import com.example.oa.system.pojo.dto.EmployeeSaveDTO;
import com.example.oa.system.pojo.vo.EmployeeVO;
import com.example.oa.system.pojo.vo.RoleOptionVO;
import com.example.oa.system.service.EmployeeService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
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
    public Result<IPage<EmployeeVO>> page(EmployeePageDTO dto, HttpServletRequest request) {
        log.info("Received request to list employees with parameters: {}", dto);
        return Result.success(employeeService.page(dto, currentEmployeeId(request)));
    }

    @GetMapping("/role-options")
    @RequirePermission("employee:list")
    public Result<List<RoleOptionVO>> roleOptions() {
        return Result.success(employeeService.roleOptions());
    }

    @GetMapping("/{id}")
    @RequirePermission("employee:list")
    public Result<EmployeeVO> getById(@PathVariable String id) {
        return Result.success(employeeService.getById(id));
    }

    @PostMapping
    @RequirePermission("employee:list")
    @OperationLog(module = "employee", action = "create", needIp = true,
            detail = "新增员工 #{#p0.realName}",
            businessId = "#result.data['employeeId']")
    public Result<Map<String, String>> create(@RequestBody EmployeeSaveDTO dto) {
        return Result.success(employeeService.create(dto));
    }

    @PutMapping("/{id}")
    @RequirePermission("employee:list")
    @OperationLog(module = "employee", action = "update", needIp = true,
            detail = "更新员工", businessId = "#p0")
    public Result<Void> update(@PathVariable String id, @RequestBody EmployeeSaveDTO dto) {
        employeeService.update(id, dto);
        return Result.success();
    }

    @DeleteMapping("/{id}")
    @RequirePermission("employee:list")
    @OperationLog(module = "employee", action = "delete", needIp = true,
            detail = "删除员工", businessId = "#p0")
    public Result<Void> delete(@PathVariable String id) {
        employeeService.delete(id);
        return Result.success();
    }

    @GetMapping("/subordinates")
    @RequirePermission("notification:publish")
    public Result<List<EmployeeVO>> getSubordinates(HttpServletRequest request) {
        String employeeId = currentEmployeeId(request);
        if (employeeId == null) {
            return Result.success(List.of());
        }
        return Result.success(employeeService.getSubordinateTree(employeeId));
    }

    private String currentEmployeeId(HttpServletRequest request) {
        String employeeId = request.getHeader("X-Employee-Id");
        if (employeeId == null || employeeId.isBlank()) {
            Object attr = request.getAttribute("employeeId");
            if (attr != null) employeeId = attr.toString();
        }
        return employeeId == null || employeeId.isBlank() ? null : employeeId;
    }
}
