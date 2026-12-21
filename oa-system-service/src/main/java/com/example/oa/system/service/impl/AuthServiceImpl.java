package com.example.oa.system.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.utils.JwtUtil;
import com.example.oa.system.mapper.*;
import com.example.oa.system.pojo.dto.LoginDTO;
import com.example.oa.system.pojo.entity.*;
import com.example.oa.system.pojo.vo.MenuVO;
import com.example.oa.system.service.AuthService;
import com.example.oa.system.service.RefreshTokenService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
public class AuthServiceImpl implements AuthService {

    private static final DateTimeFormatter DB_DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final UserMapper userMapper;
    private final EmployeeMapper employeeMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final RoleMapper roleMapper;
    private final SysRoleMenuMapper roleMenuMapper;
    private final MenuMapper menuMapper;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
    private final RefreshTokenService refreshTokenService;
    private final JwtUtil jwtUtil;

    public AuthServiceImpl(UserMapper userMapper, EmployeeMapper employeeMapper,
                           SysUserRoleMapper userRoleMapper, RoleMapper roleMapper,
                           SysRoleMenuMapper roleMenuMapper, MenuMapper menuMapper,
                           RefreshTokenService refreshTokenService, JwtUtil jwtUtil) {
        this.userMapper = userMapper;
        this.employeeMapper = employeeMapper;
        this.userRoleMapper = userRoleMapper;
        this.roleMapper = roleMapper;
        this.roleMenuMapper = roleMenuMapper;
        this.menuMapper = menuMapper;
        this.refreshTokenService = refreshTokenService;
        this.jwtUtil = jwtUtil;
    }

    @Override
    @Transactional(noRollbackFor = BusinessException.class)
    public Map<String, Object> login(LoginDTO dto, String deviceInfo, String ip) {
        SysUser exist = userMapper.selectOne(
                new QueryWrapper<SysUser>().eq("username", dto.getUsername()));
        if (exist == null) {
            throw new BusinessException("用户名或密码错误");
        }

        String now = LocalDateTime.now().format(DB_DT);

        // 检查锁定
        if (exist.getLockoutUntil() != null && exist.getLockoutUntil().compareTo(now) > 0) {
            log.warn("用户 {} 已被锁定至 {}，拒绝登录", dto.getUsername(), exist.getLockoutUntil());
            throw new BusinessException("输入次数太多，请稍后再输入");
        }

        // 锁过期自动清除
        if (exist.getLockoutUntil() != null && exist.getLockoutUntil().compareTo(now) <= 0) {
            exist.setFailedLoginCount(0);
            exist.setLockoutUntil(null);
            exist.setUpdatedAt(now);
            userMapper.updateById(exist);
        }

        // 验证密码
        if (dto.getPassword() == null || exist.getPasswordHash() == null
                || !passwordEncoder.matches(dto.getPassword(), exist.getPasswordHash())) {
            int curCount = exist.getFailedLoginCount() == null ? 0 : exist.getFailedLoginCount();
            int newCount = curCount + 1;
            exist.setFailedLoginCount(newCount);
            if (newCount >= 5) {
                exist.setLockoutUntil(LocalDateTime.now().plusMinutes(5).format(DB_DT));
                log.warn("用户 {} 登录失败 {} 次，已锁定至 {}", dto.getUsername(), newCount, exist.getLockoutUntil());
            } else {
                log.warn("用户 {} 登录失败，密码错误，第 {} 次", dto.getUsername(), newCount);
            }
            exist.setUpdatedAt(now);
            userMapper.updateById(exist);
            throw new BusinessException("用户名或密码错误");
        }

        // 登录成功
        log.info("用户 {} 登录成功，IP: {}", dto.getUsername(), ip);
        exist.setFailedLoginCount(0);
        exist.setLockoutUntil(null);
        String tokenPlain = refreshTokenService.createAndSaveRefreshToken(exist.getId(), deviceInfo, ip);
        exist.setLastLoginAt(now);
        exist.setUpdatedAt(now);
        userMapper.updateById(exist);

        // ---- 查 EmployeeId ----
        String employeeId = null;
        SysEmployee emp = employeeMapper.selectOne(
                new QueryWrapper<SysEmployee>().eq("user_id", exist.getId()));
        if (emp != null) {
            employeeId = emp.getId();
        }
        log.info("登录 JWT EmployeeId: userId={}, empFound={}, employeeId={}, deptId={}",
                exist.getId(), emp != null, employeeId,
                emp != null ? emp.getDepartmentId() : "N/A");

        // ---- 查角色 ----
        List<String> roles = new ArrayList<>();
        List<String> roleIds = new ArrayList<>();
        int maxScope = 1;
        List<SysUserRole> userRoles = userRoleMapper.selectList(
                new QueryWrapper<SysUserRole>().eq("user_id", exist.getId()));
        for (SysUserRole ur : userRoles) {
            SysRole role = roleMapper.selectById(ur.getRoleId());
            if (role != null && role.getStatus() != null && role.getStatus() == 1) {
                roles.add(role.getCode());
                roleIds.add(role.getId());
                if (role.getScope() != null && role.getScope() > maxScope) {
                    maxScope = role.getScope();
                }
            }
        }

        // ---- 查权限 ----
        Set<String> permissions = new LinkedHashSet<>();
        for (String roleId : roleIds) {
            List<SysRoleMenu> roleMenus = roleMenuMapper.selectList(
                    new QueryWrapper<SysRoleMenu>().eq("role_id", roleId));
            for (SysRoleMenu rm : roleMenus) {
                SysMenu menu = menuMapper.selectById(rm.getMenuId());
                if (menu != null && menu.getPermission() != null && !menu.getPermission().isEmpty()
                        && menu.getStatus() != null && menu.getStatus() == 1) {
                    permissions.add(menu.getPermission());
                }
            }
        }

        // ---- 构建 JWT claims（只放 Roles，不放 Permissions） ----
        // Permissions 由 Gateway 根据 role→permission 映射表解析，保持 JWT 短小
        Map<String, Object> claims = new HashMap<>();
        claims.put("UserId", exist.getId());
        claims.put("Username", exist.getUsername());
        claims.put("EmployeeId", employeeId);
        claims.put("Roles", roles);

        String token = jwtUtil.generateToken(claims);

        Map<String, Object> result = new HashMap<>();
        result.put("accessToken", token);
        result.put("refreshToken", tokenPlain);
        // 供操作日志等内部使用（不放 user 对象，避免前端无感的冗余字段）
        result.put("userId", exist.getId());

        Map<String, Object> user = new HashMap<>();
        user.put("username", exist.getUsername());
        user.put("realName", emp != null ? emp.getRealName() : exist.getUsername());
        user.put("departmentId", emp != null ? emp.getDepartmentId() : null);
        user.put("roles", roles);
        user.put("permissions", new ArrayList<>(permissions));
        user.put("scope", maxScope);

        result.put("user", user);
        return result;
    }

    @Override
    public List<MenuVO> getMenus(String userId) {
        // 1. 查用户的所有角色
        List<SysUserRole> userRoles = userRoleMapper.selectList(
                new QueryWrapper<SysUserRole>().eq("user_id", userId));
        if (userRoles.isEmpty()) return Collections.emptyList();

        List<String> roleIds = userRoles.stream().map(SysUserRole::getRoleId).collect(Collectors.toList());

        // 2. 查角色关联的菜单 ID
        Set<String> menuIds = new LinkedHashSet<>();
        for (String roleId : roleIds) {
            List<SysRoleMenu> roleMenus = roleMenuMapper.selectList(
                    new QueryWrapper<SysRoleMenu>().eq("role_id", roleId));
            for (SysRoleMenu rm : roleMenus) {
                menuIds.add(rm.getMenuId());
            }
        }
        if (menuIds.isEmpty()) return Collections.emptyList();

        // 3. 查菜单（过滤 button 和不可见）
        List<SysMenu> allMenus = menuMapper.selectList(
                new QueryWrapper<SysMenu>()
                        .in("id", menuIds)
                        .ne("type", "button")
                        .eq("visible", 1)
                        .eq("status", 1)
                        .orderByAsc("sort_order"));

        // 4. 构建树
        return buildMenuTree(allMenus, null);
    }

    // ---- 菜单树构建 ----
    private List<MenuVO> buildMenuTree(List<SysMenu> all, String parentId) {
        List<MenuVO> tree = new ArrayList<>();
        for (SysMenu m : all) {
            boolean match = (parentId == null && (m.getParentId() == null || m.getParentId().isEmpty() || "0".equals(m.getParentId())))
                    || (parentId != null && parentId.equals(m.getParentId()));
            if (!match) continue;

            MenuVO vo = new MenuVO();
            vo.setId(m.getId());
            vo.setParentId(m.getParentId());
            vo.setName(m.getName());
            vo.setType(m.getType());
            vo.setPath(m.getPath());
            vo.setComponent(m.getComponent());
            vo.setIcon(m.getIcon());
            vo.setSortOrder(m.getSortOrder());
            vo.setChildren(buildMenuTree(all, m.getId()));
            tree.add(vo);
        }
        return tree;
    }
}
