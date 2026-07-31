package com.example.oa.system.service;

import com.example.oa.system.pojo.dto.MenuSaveDTO;
import com.example.oa.system.pojo.entity.SysMenu;

import java.util.List;

public interface MenuService {
    List<SysMenu> tree();
    SysMenu getById(String id);
    void create(MenuSaveDTO dto);
    void update(String id, MenuSaveDTO dto);
    void delete(String id);
}
