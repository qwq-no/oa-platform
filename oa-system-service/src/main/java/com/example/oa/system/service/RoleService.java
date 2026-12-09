package com.example.oa.system.service;

import com.example.oa.system.pojo.dto.RoleSaveDTO;
import com.example.oa.system.pojo.entity.SysRole;

import java.util.List;
import java.util.Map;

public interface RoleService {
    List<SysRole> list();
    SysRole getById(String id);
    void create(RoleSaveDTO dto);
    void update(String id, RoleSaveDTO dto);
    void disable(String id);
    void restore(String id);
    void delete(String id);
    void assignMenus(String roleId, List<String> menuIds);
    void assignUsers(String roleId, List<String> userIds);

    /** 批量查询角色权限（供 Gateway 动态权限解析） */
    Map<String, List<String>> getPermissionsByRoleCodes(List<String> roleCodes);

    /** 批量查询角色数据范围（供 Gateway 动态 scope 解析） */
    Map<String, Integer> getScopesByRoleCodes(List<String> roleCodes);

    /** 按角色 code 查成员 userId（供档案到期提醒的兜底收件人；角色不存在返回空表） */
    List<String> getUserIdsByRoleCode(String code);
}
