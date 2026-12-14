package com.example.oa.system.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.example.oa.system.pojo.dto.RoleSaveDTO;
import com.example.oa.system.pojo.dto.RoleUserPageDTO;
import com.example.oa.system.pojo.entity.SysRole;
import com.example.oa.system.pojo.vo.EmployeeVO;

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

    /**
     * B94：分页查某角色的关联员工（角色页展开 + 远程搜索）。
     * <p>`total` 恒为该角色绑定数（与角色列表 `userCount` 同口径、不受 keyword 影响），
     * `records` 是 keyword 过滤后的一页；角色不存在抛业务异常。
     */
    IPage<EmployeeVO> pageUsers(String roleId, RoleUserPageDTO dto);
}
