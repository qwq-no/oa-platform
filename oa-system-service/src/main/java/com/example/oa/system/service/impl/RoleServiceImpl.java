package com.example.oa.system.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.utils.TokenUtil;
import com.example.oa.system.mapper.EmployeeMapper;
import com.example.oa.system.mapper.MenuMapper;
import com.example.oa.system.mapper.RoleMapper;
import com.example.oa.system.mapper.SysRoleMenuMapper;
import com.example.oa.system.mapper.SysUserRoleMapper;
import com.example.oa.system.pojo.dto.RoleSaveDTO;
import com.example.oa.system.pojo.dto.RoleUserPageDTO;
import com.example.oa.system.pojo.entity.SysMenu;
import com.example.oa.system.pojo.entity.SysRole;
import com.example.oa.system.pojo.entity.SysRoleMenu;
import com.example.oa.system.pojo.entity.SysUserRole;
import com.example.oa.system.pojo.vo.EmployeeVO;
import com.example.oa.system.service.RoleService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Slf4j
@Service
public class RoleServiceImpl implements RoleService {

    private static final DateTimeFormatter DB_DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** B94：角色用户明细的默认/最大页大小（角色页展开要一次看全） */
    private static final int USER_PAGE_SIZE_DEFAULT = 200;
    private static final int USER_PAGE_SIZE_MAX = 500;

    private final RoleMapper roleMapper;
    private final SysRoleMenuMapper roleMenuMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final MenuMapper menuMapper;
    private final EmployeeMapper employeeMapper;

    public RoleServiceImpl(RoleMapper roleMapper, SysRoleMenuMapper roleMenuMapper,
                           SysUserRoleMapper userRoleMapper, MenuMapper menuMapper,
                           EmployeeMapper employeeMapper) {
        this.roleMapper = roleMapper;
        this.roleMenuMapper = roleMenuMapper;
        this.userRoleMapper = userRoleMapper;
        this.menuMapper = menuMapper;
        this.employeeMapper = employeeMapper;
    }

    @Override
    public List<SysRole> list() {
        // 排除已删除(-1)，包含正常(1)和停用(0)
        List<SysRole> roles = roleMapper.selectList(
                new QueryWrapper<SysRole>().in("status", 0, 1).orderByAsc("created_at"));

        // 填充关联用户数
        for (SysRole role : roles) {
            long count = userRoleMapper.selectCount(
                    new QueryWrapper<SysUserRole>().eq("role_id", role.getId()));
            role.setUserCount((int) count);
        }

        return roles;
    }

    @Override
    public SysRole getById(String id) {
        SysRole role = roleMapper.selectById(id);
        if (role == null) throw new BusinessException("角色不存在");

        // 查关联菜单 ID，用于编辑弹窗回显
        List<SysRoleMenu> roleMenus = roleMenuMapper.selectList(
                new QueryWrapper<SysRoleMenu>().eq("role_id", id));
        List<String> menuIds = roleMenus.stream()
                .map(SysRoleMenu::getMenuId)
                .collect(java.util.stream.Collectors.toList());
        role.setMenuIds(menuIds);

        return role;
    }

    @Override
    @Transactional
    public void create(RoleSaveDTO dto) {
        // 自动生成角色编码
        String code = (dto.getCode() != null && !dto.getCode().isBlank())
                ? dto.getCode()
                : "ROLE_" + TokenUtil.newUuid().substring(0, 8).toUpperCase();

        if (roleMapper.selectCount(
                new QueryWrapper<SysRole>().eq("code", code)) > 0) {
            throw new BusinessException("角色编码已存在");
        }

        String now = LocalDateTime.now().format(DB_DT);
        SysRole role = new SysRole();
        role.setId(TokenUtil.newUuid());
        role.setCode(code);
        role.setName(dto.getName());
        role.setDescription(dto.getDescription());
        role.setStatus(1);
        role.setScope(dto.getScope() != null ? dto.getScope() : 1);
        role.setCreatedAt(now);
        role.setUpdatedAt(now);
        roleMapper.insert(role);

        // 保存菜单关联
        if (dto.getMenuIds() != null && !dto.getMenuIds().isEmpty()) {
            for (String menuId : dto.getMenuIds()) {
                SysRoleMenu rm = new SysRoleMenu();
                rm.setId(TokenUtil.newUuid());
                rm.setRoleId(role.getId());
                rm.setMenuId(menuId);
                roleMenuMapper.insert(rm);
            }
        }

        log.info("角色创建成功: {} ({})", dto.getName(), dto.getCode());
    }

    @Override
    @Transactional
    public void update(String id, RoleSaveDTO dto) {
        SysRole role = roleMapper.selectById(id);
        if (role == null) throw new BusinessException("角色不存在");

        // 检查编码唯一
        if (dto.getCode() != null && !dto.getCode().equals(role.getCode())) {
            if (roleMapper.selectCount(
                    new QueryWrapper<SysRole>().eq("code", dto.getCode()).ne("id", id)) > 0) {
                throw new BusinessException("角色编码已存在");
            }
            role.setCode(dto.getCode());
        }

        String now = LocalDateTime.now().format(DB_DT);
        if (dto.getName() != null) role.setName(dto.getName());
        if (dto.getDescription() != null) role.setDescription(dto.getDescription());
        if (dto.getScope() != null) role.setScope(dto.getScope());
        role.setUpdatedAt(now);
        roleMapper.updateById(role);

        // 更新菜单关联（先删后插）
        if (dto.getMenuIds() != null) {
            roleMenuMapper.delete(new QueryWrapper<SysRoleMenu>().eq("role_id", id));
            for (String menuId : dto.getMenuIds()) {
                SysRoleMenu rm = new SysRoleMenu();
                rm.setId(TokenUtil.newUuid());
                rm.setRoleId(id);
                rm.setMenuId(menuId);
                roleMenuMapper.insert(rm);
            }
        }

        log.info("角色更新成功: {} ({})", role.getName(), role.getCode());
    }

    @Override
    @Transactional
    public void disable(String id) {
        SysRole role = roleMapper.selectById(id);
        if (role == null) throw new BusinessException("角色不存在");

        // 检查是否有关联用户
        if (userRoleMapper.selectCount(
                new QueryWrapper<SysUserRole>().eq("role_id", id)) > 0) {
            throw new BusinessException("该角色下有关联用户，无法停用");
        }

        String now = LocalDateTime.now().format(DB_DT);
        role.setStatus(0);
        role.setUpdatedAt(now);
        roleMapper.updateById(role);

        log.info("角色停用: {} ({})", role.getName(), role.getCode());
    }

    @Override
    @Transactional
    public void restore(String id) {
        SysRole role = roleMapper.selectById(id);
        if (role == null) throw new BusinessException("角色不存在");
        if (role.getStatus() == null || role.getStatus() != 0) {
            throw new BusinessException("该角色不是停用状态");
        }

        String now = LocalDateTime.now().format(DB_DT);
        role.setStatus(1);
        role.setUpdatedAt(now);
        roleMapper.updateById(role);

        log.info("角色恢复: {} ({})", role.getName(), role.getCode());
    }

    @Override
    @Transactional
    public void delete(String id) {
        SysRole role = roleMapper.selectById(id);
        if (role == null) throw new BusinessException("角色不存在");

        // 检查是否有关联用户
        if (userRoleMapper.selectCount(
                new QueryWrapper<SysUserRole>().eq("role_id", id)) > 0) {
            throw new BusinessException("该角色下有关联用户，无法删除");
        }

        // 标记删除（status=-1）
        String now = LocalDateTime.now().format(DB_DT);
        role.setStatus(-1);
        role.setDeletedAt(now);
        role.setUpdatedAt(now);
        roleMapper.updateById(role);

        // 清理关联菜单
        roleMenuMapper.delete(new QueryWrapper<SysRoleMenu>().eq("role_id", id));

        log.info("角色删除: {} ({})", role.getName(), role.getCode());
    }

    @Override
    @Transactional
    public void assignMenus(String roleId, List<String> menuIds) {
        SysRole role = roleMapper.selectById(roleId);
        if (role == null) throw new BusinessException("角色不存在");

        // 删旧
        roleMenuMapper.delete(new QueryWrapper<SysRoleMenu>().eq("role_id", roleId));

        // 插新
        if (menuIds != null) {
            for (String menuId : menuIds) {
                SysRoleMenu rm = new SysRoleMenu();
                rm.setId(TokenUtil.newUuid());
                rm.setRoleId(roleId);
                rm.setMenuId(menuId);
                roleMenuMapper.insert(rm);
            }
        }

        log.info("角色 [{}] 分配菜单: {} 个", role.getCode(), menuIds != null ? menuIds.size() : 0);
    }

    @Override
    @Transactional
    public void assignUsers(String roleId, List<String> userIds) {
        SysRole role = roleMapper.selectById(roleId);
        if (role == null) throw new BusinessException("角色不存在");

        // 删旧
        userRoleMapper.delete(new QueryWrapper<SysUserRole>().eq("role_id", roleId));

        // 插新
        if (userIds != null) {
            for (String userId : userIds) {
                SysUserRole ur = new SysUserRole();
                ur.setId(TokenUtil.newUuid());
                ur.setUserId(userId);
                ur.setRoleId(roleId);
                userRoleMapper.insert(ur);
            }
        }

        log.info("角色 [{}] 分配用户: {} 个", role.getCode(), userIds != null ? userIds.size() : 0);
    }

    // ==================== 批量权限查询 ====================

    @Override
    public Map<String, List<String>> getPermissionsByRoleCodes(List<String> roleCodes) {
        Map<String, List<String>> result = new LinkedHashMap<>();
        if (roleCodes == null || roleCodes.isEmpty()) return result;

        for (String code : roleCodes) {
            SysRole role = roleMapper.selectOne(
                    new QueryWrapper<SysRole>().eq("code", code).eq("status", 1));
            if (role == null) {
                result.put(code, List.of());
                continue;
            }

            List<SysRoleMenu> roleMenus = roleMenuMapper.selectList(
                    new QueryWrapper<SysRoleMenu>().eq("role_id", role.getId()));
            List<String> permissions = new ArrayList<>();
            for (SysRoleMenu rm : roleMenus) {
                SysMenu menu = menuMapper.selectById(rm.getMenuId());
                if (menu != null && menu.getPermission() != null && !menu.getPermission().isEmpty()
                        && menu.getStatus() != null && menu.getStatus() == 1) {
                    permissions.add(menu.getPermission());
                }
            }
            result.put(code, permissions);
        }

        return result;
    }

    @Override
    public Map<String, Integer> getScopesByRoleCodes(List<String> roleCodes) {
        Map<String, Integer> result = new LinkedHashMap<>();
        if (roleCodes == null || roleCodes.isEmpty()) return result;

        for (String code : roleCodes) {
            SysRole role = roleMapper.selectOne(
                    new QueryWrapper<SysRole>().eq("code", code).eq("status", 1));
            result.put(code, role != null && role.getScope() != null ? role.getScope() : 1);
        }

        return result;
    }

    @Override
    public List<String> getUserIdsByRoleCode(String code) {        if (code == null || code.isBlank()) return List.of();
        SysRole role = roleMapper.selectOne(new QueryWrapper<SysRole>()
                .eq("code", code.trim())
                .in("status", 0, 1)
                .isNull("deleted_at")
                .last("LIMIT 1"));
        if (role == null) return List.of();
        return userRoleMapper.selectList(new QueryWrapper<SysUserRole>().eq("role_id", role.getId()))
                .stream()
                .map(SysUserRole::getUserId)
                .filter(Objects::nonNull)
                .distinct()
                .collect(java.util.stream.Collectors.toList());
    }

    // ==================== 角色成员明细（B94） ====================

    @Override
    public IPage<EmployeeVO> pageUsers(String roleId, RoleUserPageDTO dto) {
        SysRole role = (roleId == null || roleId.isBlank()) ? null : roleMapper.selectById(roleId);
        if (role == null || role.getDeletedAt() != null
                || (role.getStatus() != null && role.getStatus() == -1)) {
            throw new BusinessException("角色不存在");
        }

        RoleUserPageDTO query = dto != null ? dto : new RoleUserPageDTO();
        long current = (query.getPage() == null || query.getPage() < 1) ? 1 : query.getPage();
        long size = clampPageSize(query.getPageSize());
        String keyword = (query.getKeyword() == null || query.getKeyword().isBlank())
                ? null : query.getKeyword().trim();

        IPage<EmployeeVO> result = employeeMapper.selectPageByRole(
                new Page<>(current, size), role.getId(), keyword);

        // total 与角色列表 userCount 同口径（sys_user_role 绑定数），不随 keyword 变
        long total = userRoleMapper.selectCount(
                new QueryWrapper<SysUserRole>().eq("role_id", role.getId()));
        result.setTotal(total);
        result.setPages((total + size - 1) / size);
        return result;
    }

    private long clampPageSize(Integer pageSize) {
        if (pageSize == null) return USER_PAGE_SIZE_DEFAULT;
        if (pageSize < 1) return 1;
        return Math.min(pageSize, USER_PAGE_SIZE_MAX);
    }
}
