package com.example.oa.system.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.example.oa.common.annotation.OperationLog;
import com.example.oa.common.annotation.RequirePermission;
import com.example.oa.common.result.Result;
import com.example.oa.system.pojo.dto.RoleMenuDTO;
import com.example.oa.system.pojo.dto.RoleSaveDTO;
import com.example.oa.system.pojo.dto.RoleUserDTO;
import com.example.oa.system.pojo.dto.RoleUserPageDTO;
import com.example.oa.system.pojo.entity.SysRole;
import com.example.oa.system.pojo.vo.EmployeeVO;
import com.example.oa.system.service.RoleService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/roles")
public class RoleController {

    private final RoleService roleService;

    public RoleController(RoleService roleService) {
        this.roleService = roleService;
    }

    @GetMapping
    public Result<List<SysRole>> list() {
        return Result.success(roleService.list());
    }

    @GetMapping("/{id}")
    public Result<SysRole> getById(@PathVariable String id) {
        return Result.success(roleService.getById(id));
    }

    @PostMapping
    @OperationLog(module = "role", action = "create", needIp = true, detail = "新增角色 #{#p0.name}")
    public Result<Void> create(@RequestBody RoleSaveDTO dto) {
        roleService.create(dto);
        return Result.success();
    }

    @PutMapping("/{id}")
    @OperationLog(module = "role", action = "update", detail = "编辑角色", businessId = "#p0")
    public Result<Void> update(@PathVariable String id, @RequestBody RoleSaveDTO dto) {
        roleService.update(id, dto);
        return Result.success();
    }

    @PutMapping("/{id}/disable")
    @OperationLog(module = "role", action = "disable", needIp = true,
            detail = "停用角色", businessId = "#p0")
    public Result<Void> disable(@PathVariable String id) {
        roleService.disable(id);
        return Result.success();
    }

    @PutMapping("/{id}/restore")
    @OperationLog(module = "role", action = "restore", needIp = true,
            detail = "恢复角色", businessId = "#p0")
    public Result<Void> restore(@PathVariable String id) {
        roleService.restore(id);
        return Result.success();
    }

    @DeleteMapping("/{id}")
    @OperationLog(module = "role", action = "delete", needIp = true,
            detail = "删除角色", businessId = "#p0")
    public Result<Void> delete(@PathVariable String id) {
        roleService.delete(id);
        return Result.success();
    }

    @PutMapping("/{id}/menus")
    @OperationLog(module = "role", action = "assign-menus", needIp = true,
            detail = "分配菜单", businessId = "#p0")
    public Result<Void> assignMenus(@PathVariable String id, @RequestBody RoleMenuDTO dto) {
        roleService.assignMenus(id, dto.getMenuIds());
        return Result.success();
    }

    @PutMapping("/{id}/users")
    @OperationLog(module = "role", action = "assign-users", needIp = true,
            detail = "分配用户", businessId = "#p0")
    public Result<Void> assignUsers(@PathVariable String id, @RequestBody RoleUserDTO dto) {
        roleService.assignUsers(id, dto.getUserIds());
        return Result.success();
    }

    /**
     * B94：角色关联用户明细（只读）。`total` 恒为该角色绑定数，`records` 是 keyword 过滤后的一页。
     */
    @GetMapping("/{id}/users")
    @RequirePermission("role:list")
    public Result<IPage<EmployeeVO>> pageUsers(@PathVariable String id, RoleUserPageDTO dto) {
        return Result.success(roleService.pageUsers(id, dto));
    }
}
