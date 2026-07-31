package com.example.oa.system.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.example.oa.common.utils.JwtUtil;
import com.example.oa.common.utils.TokenUtil;
import com.example.oa.system.mapper.*;
import com.example.oa.system.pojo.entity.*;
import com.example.oa.system.service.RefreshTokenService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
public class RefreshTokenServiceImpl implements RefreshTokenService {

    private static final DateTimeFormatter DB_DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private final long refreshDays = 30;

    private final JwtUtil jwtUtil;
    private final RefreshTokenMapper refreshTokenMapper;
    private final UserMapper userMapper;
    private final EmployeeMapper employeeMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final RoleMapper roleMapper;
    private final SysRoleMenuMapper roleMenuMapper;
    private final MenuMapper menuMapper;

    public RefreshTokenServiceImpl(RefreshTokenMapper refreshTokenMapper, JwtUtil jwtUtil,
                                   UserMapper userMapper, EmployeeMapper employeeMapper,
                                   SysUserRoleMapper userRoleMapper, RoleMapper roleMapper,
                                   SysRoleMenuMapper roleMenuMapper, MenuMapper menuMapper) {
        this.refreshTokenMapper = refreshTokenMapper;
        this.jwtUtil = jwtUtil;
        this.userMapper = userMapper;
        this.employeeMapper = employeeMapper;
        this.userRoleMapper = userRoleMapper;
        this.roleMapper = roleMapper;
        this.roleMenuMapper = roleMenuMapper;
        this.menuMapper = menuMapper;
    }

    @Override
    public String createAndSaveRefreshToken(String userId, String deviceInfo, String ip) {
        String tokenPlain = TokenUtil.generateTokenPlain(32);
        String tokenHash = TokenUtil.sha256Hex(tokenPlain);
        String now = nowStr();

        SysRefreshToken rt = new SysRefreshToken();
        rt.setId(TokenUtil.newUuid());
        rt.setUserId(userId);
        rt.setTokenHash(tokenHash);
        rt.setIssuedAt(now);
        rt.setExpiresAt(nowPlusDays(refreshDays));
        rt.setRevoked(false);
        rt.setDeviceInfo(deviceInfo);
        rt.setIp(ip);
        rt.setCreatedAt(now);
        rt.setUpdatedAt(now);

        refreshTokenMapper.insert(rt);
        return tokenPlain;
    }

    @Override
    public SysRefreshToken validateRefreshToken(String tokenPlain) {
        if (tokenPlain == null || tokenPlain.isBlank()) return null;
        String tokenHash = TokenUtil.sha256Hex(tokenPlain);
        SysRefreshToken rt = refreshTokenMapper.selectByTokenHash(tokenHash);
        if (rt == null) return null;
        if (Boolean.TRUE.equals(rt.getRevoked())) return null;
        if (isExpired(rt.getExpiresAt())) return null;
        return rt;
    }

    @Override
    @Transactional
    public Map<String, Object> validateAndRotate(String oldPlain, String ip, String deviceInfo) {
        if (oldPlain == null || oldPlain.isBlank()) return null;

        String oldHash = TokenUtil.sha256Hex(oldPlain);
        SysRefreshToken oldRec = refreshTokenMapper.selectByTokenHashForUpdate(oldHash);
        if (oldRec == null || Boolean.TRUE.equals(oldRec.getRevoked()) || isExpired(oldRec.getExpiresAt())) {
            return null;
        }

        String now = nowStr();
        String newId = TokenUtil.newUuid();
        String newPlain = TokenUtil.generateTokenPlain(32);
        String newHash = TokenUtil.sha256Hex(newPlain);

        // 生成新 JWT（包含完整 claims，与登录时一致）
        // 查用户信息
        SysUser exist = userMapper.selectById(oldRec.getUserId());

        // 查 EmployeeId
        String employeeId = null;
        SysEmployee emp = employeeMapper.selectOne(
                new QueryWrapper<SysEmployee>().eq("user_id", oldRec.getUserId()));
        if (emp != null) {
            employeeId = emp.getId();
        }

        // 查角色
        List<String> roles = new ArrayList<>();
        List<String> roleIds = new ArrayList<>();
        List<SysUserRole> userRoles = userRoleMapper.selectList(
                new QueryWrapper<SysUserRole>().eq("user_id", oldRec.getUserId()));
        for (SysUserRole ur : userRoles) {
            SysRole role = roleMapper.selectById(ur.getRoleId());
            if (role != null && role.getStatus() != null && role.getStatus() == 1) {
                roles.add(role.getCode());
                roleIds.add(role.getId());
            }
        }

        // 查权限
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

        Map<String, Object> claims = new HashMap<>();
        claims.put("UserId", oldRec.getUserId());
        if (exist != null) {
            claims.put("Username", exist.getUsername());
        }
        if (employeeId != null) {
            claims.put("EmployeeId", employeeId);
        }
        claims.put("Roles", roles);
        String token = jwtUtil.generateToken(claims);

        // 插入新 refresh token
        SysRefreshToken newRec = new SysRefreshToken();
        newRec.setId(newId);
        newRec.setUserId(oldRec.getUserId());
        newRec.setTokenHash(newHash);
        newRec.setIssuedAt(now);
        newRec.setExpiresAt(nowPlusDays(refreshDays));
        newRec.setRevoked(false);
        newRec.setDeviceInfo(deviceInfo);
        newRec.setIp(ip);
        newRec.setCreatedAt(now);
        newRec.setUpdatedAt(now);
        refreshTokenMapper.insert(newRec);

        // 撤销旧 token
        oldRec.setRevoked(true);
        oldRec.setRevokedAt(now);
        oldRec.setLastUsedAt(now);
        oldRec.setReplacedBy(newId);
        oldRec.setUpdatedAt(now);
        refreshTokenMapper.updateById(oldRec);

        Map<String, Object> result = new HashMap<>();
        Map<String, Object> user = new HashMap<>();
        result.put("accessToken", token);
        result.put("refreshToken", newPlain);
        if (exist != null) {
            user.put("userCode", String.format("%06d", exist.getUserCode()));
            user.put("username", exist.getUsername());
            user.put("realName", emp != null ? emp.getRealName() : (exist != null ? exist.getUsername() : ""));
        }
        user.put("roles", roles);
        user.put("permissions", new ArrayList<>(permissions));
        result.put("user", user);
        return result;
    }

    @Override
    @Transactional
    public boolean revokeByPlain(String tokenPlain) {
        if (tokenPlain == null || tokenPlain.isBlank()) return false;
        String tokenHash = TokenUtil.sha256Hex(tokenPlain);
        SysRefreshToken rec = refreshTokenMapper.selectByTokenHash(tokenHash);
        if (rec == null || Boolean.TRUE.equals(rec.getRevoked())) return false;
        String now = nowStr();
        rec.setRevoked(true);
        rec.setRevokedAt(now);
        rec.setUpdatedAt(now);
        refreshTokenMapper.updateById(rec);
        return true;
    }

    @Override
    @Transactional
    public int revokeAllForUser(String userId) {
        return refreshTokenMapper.revokeAllByUserId(userId, nowStr());
    }

    // --- helpers ---
    private String nowStr() {
        return LocalDateTime.now().format(DB_DT);
    }

    private String nowPlusDays(long days) {
        return LocalDateTime.now().plusDays(days).format(DB_DT);
    }

    private boolean isExpired(String expiresAt) {
        if (expiresAt == null || expiresAt.isBlank()) return true;
        try {
            return LocalDateTime.parse(expiresAt, DB_DT).isBefore(LocalDateTime.now());
        } catch (Exception e) {
            return true;
        }
    }
}
