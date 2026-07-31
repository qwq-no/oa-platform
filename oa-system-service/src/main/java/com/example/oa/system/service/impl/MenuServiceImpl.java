package com.example.oa.system.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.utils.TokenUtil;
import com.example.oa.system.mapper.MenuMapper;
import com.example.oa.system.mapper.SysRoleMenuMapper;
import com.example.oa.system.pojo.dto.MenuSaveDTO;
import com.example.oa.system.pojo.entity.SysMenu;
import com.example.oa.system.pojo.entity.SysRoleMenu;
import com.example.oa.system.service.MenuService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

@Slf4j
@Service
public class MenuServiceImpl implements MenuService {

    private static final DateTimeFormatter DB_DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final MenuMapper menuMapper;
    private final SysRoleMenuMapper roleMenuMapper;

    public MenuServiceImpl(MenuMapper menuMapper, SysRoleMenuMapper roleMenuMapper) {
        this.menuMapper = menuMapper;
        this.roleMenuMapper = roleMenuMapper;
    }

    @Override
    public List<SysMenu> tree() {
        // 管理后台返回全部菜单（平铺），前端自行构建树
        return menuMapper.selectList(
                new QueryWrapper<SysMenu>().eq("status", 1).orderByAsc("sort_order"));
    }

    @Override
    public SysMenu getById(String id) {
        SysMenu menu = menuMapper.selectById(id);
        if (menu == null) throw new BusinessException("菜单不存在");
        return menu;
    }

    @Override
    @Transactional
    public void create(MenuSaveDTO dto) {
        String now = LocalDateTime.now().format(DB_DT);
        SysMenu menu = new SysMenu();
        menu.setId(TokenUtil.newUuid());
        menu.setParentId(dto.getParentId());
        menu.setName(dto.getName());
        menu.setType(dto.getType() != null ? dto.getType() : "menu");
        menu.setPath(dto.getPath());
        menu.setComponent(dto.getComponent());
        menu.setIcon(dto.getIcon());
        menu.setPermission(dto.getPermission());
        menu.setSortOrder(dto.getSortOrder() != null ? dto.getSortOrder() : 0);
        menu.setVisible(dto.getVisible() != null ? dto.getVisible() : 1);
        menu.setStatus(1);
        menu.setCreatedAt(now);
        menu.setUpdatedAt(now);
        menuMapper.insert(menu);

        log.info("菜单创建成功: {} ({})", dto.getName(), dto.getType());
    }

    @Override
    @Transactional
    public void update(String id, MenuSaveDTO dto) {
        SysMenu menu = menuMapper.selectById(id);
        if (menu == null) throw new BusinessException("菜单不存在");

        String now = LocalDateTime.now().format(DB_DT);
        if (dto.getParentId() != null) menu.setParentId(dto.getParentId());
        if (dto.getName() != null) menu.setName(dto.getName());
        if (dto.getType() != null) menu.setType(dto.getType());
        if (dto.getPath() != null) menu.setPath(dto.getPath());
        if (dto.getComponent() != null) menu.setComponent(dto.getComponent());
        if (dto.getIcon() != null) menu.setIcon(dto.getIcon());
        if (dto.getPermission() != null) menu.setPermission(dto.getPermission());
        if (dto.getSortOrder() != null) menu.setSortOrder(dto.getSortOrder());
        if (dto.getVisible() != null) menu.setVisible(dto.getVisible());
        menu.setUpdatedAt(now);
        menuMapper.updateById(menu);

        log.info("菜单更新成功: {}", menu.getName());
    }

    @Override
    @Transactional
    public void delete(String id) {
        SysMenu menu = menuMapper.selectById(id);
        if (menu == null) throw new BusinessException("菜单不存在");

        // 检查子菜单
        if (menuMapper.selectCount(
                new QueryWrapper<SysMenu>().eq("parent_id", id).eq("status", 1)) > 0) {
            throw new BusinessException("该菜单下还有子菜单，无法删除");
        }

        // 软删除
        String now = LocalDateTime.now().format(DB_DT);
        menu.setStatus(0);
        menu.setUpdatedAt(now);
        menuMapper.updateById(menu);

        // 清理关联
        roleMenuMapper.delete(new QueryWrapper<SysRoleMenu>().eq("menu_id", id));

        log.info("菜单删除: {}", menu.getName());
    }
}
