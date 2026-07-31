package com.example.oa.system.controller;

import com.example.oa.common.result.Result;
import com.example.oa.system.pojo.dto.MenuSaveDTO;
import com.example.oa.system.pojo.entity.SysMenu;
import com.example.oa.system.service.MenuService;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.concurrent.Callable;

@RestController
@RequestMapping("/menus")
public class MenuController {

    private final MenuService menuService;

    public MenuController(MenuService menuService) {
        this.menuService = menuService;
    }

    @GetMapping
    public Callable<Result<List<SysMenu>>> tree() {
        return () -> Result.success(menuService.tree());
    }

    @GetMapping("/{id}")
    public Callable<Result<SysMenu>> getById(@PathVariable String id) {
        return () -> Result.success(menuService.getById(id));
    }

    @PostMapping
    public Callable<Result<Void>> create(@RequestBody MenuSaveDTO dto) {
        return () -> {
            menuService.create(dto);
            return Result.success();
        };
    }

    @PutMapping("/{id}")
    public Callable<Result<Void>> update(@PathVariable String id, @RequestBody MenuSaveDTO dto) {
        return () -> {
            menuService.update(id, dto);
            return Result.success();
        };
    }

    @DeleteMapping("/{id}")
    public Callable<Result<Void>> delete(@PathVariable String id) {
        return () -> {
            menuService.delete(id);
            return Result.success();
        };
    }
}
