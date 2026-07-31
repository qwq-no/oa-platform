package com.example.oa.system.service;

import com.example.oa.system.pojo.dto.LoginDTO;
import com.example.oa.system.pojo.vo.MenuVO;

import java.util.List;
import java.util.Map;

public interface AuthService {
    Map<String, Object> login(LoginDTO dto, String deviceInfo, String ip);

    /**
     * 获取当前用户的动态菜单树。
     * 按角色查权限 → 过滤 type=button 和 invisible → 构建树结构。
     */
    List<MenuVO> getMenus(String userId);
}
