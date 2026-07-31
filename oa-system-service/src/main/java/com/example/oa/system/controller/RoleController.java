package com.example.oa.system.controller;

import com.example.oa.common.result.Result;
import com.example.oa.system.pojo.dto.RoleMenuDTO;
import com.example.oa.system.pojo.dto.RoleSaveDTO;
import com.example.oa.system.pojo.dto.RoleUserDTO;
import com.example.oa.system.pojo.entity.SysRole;
import com.example.oa.system.service.RoleService;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.concurrent.Callable;

@RestController
@RequestMapping("/roles")
public class RoleController {

    private final RoleService roleService;

    public RoleController(RoleService roleService) {
        this.roleService = roleService;
    }

    @GetMapping
    public Callable<Result<List<SysRole>>> list() {
        return () -> Result.success(roleService.list());
    }

    @GetMapping("/{id}")
    public Callable<Result<SysRole>> getById(@PathVariable String id) {
        return () -> Result.success(roleService.getById(id));
    }

    @PostMapping
    public Callable<Result<Void>> create(@RequestBody RoleSaveDTO dto) {
        return () -> {
            roleService.create(dto);
            return Result.success();
        };
    }

    @PutMapping("/{id}")
    public Callable<Result<Void>> update(@PathVariable String id, @RequestBody RoleSaveDTO dto) {
        return () -> {
            roleService.update(id, dto);
            return Result.success();
        };
    }

    @PutMapping("/{id}/disable")
    public Callable<Result<Void>> disable(@PathVariable String id) {
        return () -> {
            roleService.disable(id);
            return Result.success();
        };
    }

    @PutMapping("/{id}/restore")
    public Callable<Result<Void>> restore(@PathVariable String id) {
        return () -> {
            roleService.restore(id);
            return Result.success();
        };
    }

    @DeleteMapping("/{id}")
    public Callable<Result<Void>> delete(@PathVariable String id) {
        return () -> {
            roleService.delete(id);
            return Result.success();
        };
    }

    @PutMapping("/{id}/menus")
    public Callable<Result<Void>> assignMenus(@PathVariable String id, @RequestBody RoleMenuDTO dto) {
        return () -> {
            roleService.assignMenus(id, dto.getMenuIds());
            return Result.success();
        };
    }

    @PutMapping("/{id}/users")
    public Callable<Result<Void>> assignUsers(@PathVariable String id, @RequestBody RoleUserDTO dto) {
        return () -> {
            roleService.assignUsers(id, dto.getUserIds());
            return Result.success();
        };
    }
}
