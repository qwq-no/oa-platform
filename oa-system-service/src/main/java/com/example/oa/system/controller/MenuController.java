package com.example.oa.system.controller;

import com.example.oa.common.annotation.OperationLog;
import com.example.oa.common.result.Result;
import com.example.oa.system.pojo.dto.MenuSaveDTO;
import com.example.oa.system.pojo.entity.SysMenu;
import com.example.oa.system.service.MenuService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/menus")
public class MenuController {

    private final MenuService menuService;

    public MenuController(MenuService menuService) {
        this.menuService = menuService;
    }

    @GetMapping
    public Result<List<SysMenu>> tree() {
        return Result.success(menuService.tree());
    }

    @GetMapping("/{id}")
    public Result<SysMenu> getById(@PathVariable String id) {
        return Result.success(menuService.getById(id));
    }

    @PostMapping
    @OperationLog(module = "menu", action = "create", needIp = true, detail = "新增菜单 #{#p0.name}")
    public Result<Void> create(@RequestBody MenuSaveDTO dto) {
        menuService.create(dto);
        return Result.success();
    }

    @PutMapping("/{id}")
    @OperationLog(module = "menu", action = "update", detail = "编辑菜单", businessId = "#p0")
    public Result<Void> update(@PathVariable String id, @RequestBody MenuSaveDTO dto) {
        menuService.update(id, dto);
        return Result.success();
    }

    @DeleteMapping("/{id}")
    @OperationLog(module = "menu", action = "delete", needIp = true,
            detail = "删除菜单", businessId = "#p0")
    public Result<Void> delete(@PathVariable String id) {
        menuService.delete(id);
        return Result.success();
    }
}
