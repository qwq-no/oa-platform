package com.example.oa.system.controller;

import com.example.oa.common.result.Result;
import com.example.oa.system.pojo.vo.DepartmentVO;
import com.example.oa.system.pojo.vo.EmployeeVO;
import com.example.oa.system.service.DepartmentService;
import com.example.oa.system.service.EmployeeService;
import com.example.oa.system.service.RoleService;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 内部 Feign 端点 — 供 oa-business-service 通过 OpenFeign 调用。
 * <p>
 * 不走 Gateway，不加 @RequirePermission，路径统一 /api/internal/**。
 */
@RestController
@RequestMapping("/internal")
public class InternalController {

    private final EmployeeService employeeService;
    private final DepartmentService departmentService;
    private final RoleService roleService;

    public InternalController(EmployeeService employeeService, DepartmentService departmentService,
                               RoleService roleService) {
        this.employeeService = employeeService;
        this.departmentService = departmentService;
        this.roleService = roleService;
    }

    @GetMapping("/employees/{id}")
    public Result<EmployeeVO> getEmployeeById(@PathVariable String id) {
        return Result.success(employeeService.getById(id));
    }

    @GetMapping("/employees/count")
    public Result<Long> getEmployeeCount() {
        return Result.success(employeeService.countActive());
    }

    @GetMapping("/departments")
    public Result<List<DepartmentVO>> listDepartments() {
        return Result.success(departmentService.tree());
    }

    @GetMapping("/departments/{id}")
    public Result<DepartmentVO> getDepartmentById(@PathVariable String id) {
        return Result.success(departmentService.getById(id));
    }

    @GetMapping("/employees/{id}/subordinates")
    public Result<List<String>> getSubordinateIds(@PathVariable String id) {
        return Result.success(employeeService.getSubordinateIds(id));
    }

    @GetMapping("/departments/{id}/employee-ids")
    public Result<List<String>> getEmployeeIdsByDepartment(@PathVariable String id) {
        return Result.success(departmentService.getEmployeeUserIds(id));
    }

    /** 批量查询角色权限（供 Gateway 动态权限解析，Redis 缓存 miss 时回调） */
    @GetMapping("/roles/permissions")
    public Result<Map<String, List<String>>> getRolePermissions(@RequestParam List<String> roleCodes) {
        return Result.success(roleService.getPermissionsByRoleCodes(roleCodes));
    }

    /** 批量查询角色数据范围（供 Gateway 动态 scope 解析，Redis 缓存 miss 时回调） */
    @GetMapping("/roles/scopes")
    public Result<Map<String, Integer>> getRoleScopes(@RequestParam List<String> roleCodes) {
        return Result.success(roleService.getScopesByRoleCodes(roleCodes));
    }

    /** 获取部门及所有子部门 ID 列表（供看板统计） */
    @GetMapping("/departments/{id}/sub-ids")
    public Result<List<String>> getSubDeptIds(@PathVariable String id) {
        return Result.success(departmentService.getSubDeptIds(id));
    }

    /** 获取直属下属员工ID列表（供请假审批、看板统计） */
    @GetMapping("/employees/direct-subordinates/{id}")
    public Result<List<String>> getDirectSubordinateIds(@PathVariable String id) {
        return Result.success(employeeService.getDirectSubordinateIds(id));
    }

    /** 根据部门ID列表查询在职员工的 employeeId（供看板统计） */
    @GetMapping("/employees/by-departments")
    public Result<List<String>> getEmployeeIdsByDepartments(@RequestParam List<String> deptIds) {
        return Result.success(employeeService.getEmployeeIdsByDepartments(deptIds));
    }

    /** 按角色 code 查成员 userId（供档案到期提醒的收件人兜底） */
    @GetMapping("/roles/{code}/user-ids")
    public Result<List<String>> getRoleUserIds(@PathVariable String code) {
        return Result.success(roleService.getUserIdsByRoleCode(code));
    }
}
