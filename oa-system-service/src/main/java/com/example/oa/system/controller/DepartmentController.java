package com.example.oa.system.controller;

import com.example.oa.common.annotation.OperationLog;
import com.example.oa.common.annotation.RequirePermission;
import com.example.oa.common.result.Result;
import com.example.oa.system.pojo.dto.DepartmentSaveDTO;
import com.example.oa.system.pojo.vo.DepartmentVO;
import com.example.oa.system.service.DepartmentService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Slf4j
@RestController
@RequestMapping("/departments")
public class DepartmentController {

    private final DepartmentService departmentService;

    public DepartmentController(DepartmentService departmentService) {
        this.departmentService = departmentService;
    }

    // ================= 正常部门（树） =================
    @GetMapping
    @RequirePermission("department:list")
    public Result<List<DepartmentVO>> tree() {
        return Result.success(departmentService.tree());
    }

    // ================= 我的部门树（仅当前部门及子部门，供通知发布选择） =================
    @GetMapping("/my-tree")
    @RequirePermission("notification:publish")
    public Result<List<DepartmentVO>> myTree(HttpServletRequest request) {
        String employeeId = request.getHeader("X-Employee-Id");
        log.info("myTree X-Employee-Id: '{}'", employeeId);
        return Result.success(departmentService.myTree(employeeId));
    }

    // ================= 已停用部门列表 =================
    @GetMapping("/disabled")
    @RequirePermission("department:list")
    public Result<List<DepartmentVO>> disabledList() {
        return Result.success(departmentService.disabledList());
    }

    @GetMapping("/{id}")
    @RequirePermission("department:list")
    public Result<DepartmentVO> getById(@PathVariable String id) {
        return Result.success(departmentService.getById(id));
    }

    @PostMapping
    @RequirePermission("department:list")
    @OperationLog(module = "department", action = "create", needIp = true, detail = "新增部门 #{#p0.name}")
    public Result<Void> create(@RequestBody DepartmentSaveDTO dto) {
        departmentService.create(dto);
        return Result.success();
    }

    @PutMapping("/{id}")
    @RequirePermission("department:list")
    @OperationLog(module = "department", action = "update", detail = "编辑部门", businessId = "#p0")
    public Result<Void> update(@PathVariable String id, @RequestBody DepartmentSaveDTO dto) {
        departmentService.update(id, dto);
        return Result.success();
    }

    // ================= 停用 =================
    @PutMapping("/{id}/disable")
    @RequirePermission("department:list")
    @OperationLog(module = "department", action = "disable", needIp = true,
            detail = "停用部门", businessId = "#p0")
    public Result<Void> disable(@PathVariable String id) {
        departmentService.disable(id);
        return Result.success();
    }

    // ================= 恢复 =================
    @PutMapping("/{id}/restore")
    @RequirePermission("department:list")
    @OperationLog(module = "department", action = "restore", needIp = true,
            detail = "恢复部门", businessId = "#p0")
    public Result<Void> restore(@PathVariable String id) {
        departmentService.restore(id);
        return Result.success();
    }

    // ================= 删除（标记删除，30 天后自动清理） =================
    @DeleteMapping("/{id}")
    @RequirePermission("department:list")
    @OperationLog(module = "department", action = "delete", needIp = true,
            detail = "删除部门", businessId = "#p0")
    public Result<Void> delete(@PathVariable String id) {
        departmentService.delete(id);
        return Result.success();
    }
}
