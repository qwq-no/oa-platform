package com.example.oa.system.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.utils.TokenUtil;
import com.example.oa.system.mapper.DepartmentMapper;
import com.example.oa.system.mapper.EmployeeMapper;
import com.example.oa.system.mapper.EmployeeReportRelationMapper;
import com.example.oa.system.mapper.RoleMapper;
import com.example.oa.system.mapper.SysUserRoleMapper;
import com.example.oa.system.mapper.UserMapper;
import com.example.oa.system.pojo.dto.EmployeePageDTO;
import com.example.oa.system.pojo.dto.EmployeeSaveDTO;
import com.example.oa.system.pojo.entity.EmployeeReportRelation;
import com.example.oa.system.pojo.entity.SysDepartment;
import com.example.oa.system.pojo.entity.SysEmployee;
import com.example.oa.system.pojo.entity.SysRole;
import com.example.oa.system.pojo.entity.SysUser;
import com.example.oa.system.pojo.entity.SysUserRole;
import com.example.oa.system.pojo.vo.EmployeeVO;
import com.example.oa.system.pojo.vo.RoleOptionVO;
import com.example.oa.system.service.EmployeeService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
public class EmployeeServiceImpl implements EmployeeService {

    private static final DateTimeFormatter DB_DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final EmployeeMapper employeeMapper;
    private final UserMapper userMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final RoleMapper roleMapper;
    private final EmployeeReportRelationMapper reportRelationMapper;
    private final DepartmentMapper departmentMapper;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    @Value("${app.default-password:123456}")
    private String defaultPassword;

    public EmployeeServiceImpl(EmployeeMapper employeeMapper, UserMapper userMapper,
                               SysUserRoleMapper userRoleMapper, RoleMapper roleMapper,
                               EmployeeReportRelationMapper reportRelationMapper,
                               DepartmentMapper departmentMapper) {
        this.employeeMapper = employeeMapper;
        this.userMapper = userMapper;
        this.userRoleMapper = userRoleMapper;
        this.roleMapper = roleMapper;
        this.reportRelationMapper = reportRelationMapper;
        this.departmentMapper = departmentMapper;
    }

    @Override
    public IPage<EmployeeVO> page(EmployeePageDTO dto, String currentEmployeeId) {
        String relation = normalizeRelation(dto.getRelation());
        List<String> relationIds = null;
        if (relation != null) {
            if (currentEmployeeId == null || currentEmployeeId.isBlank()) {
                return new Page<>(dto.getPage(), dto.getPageSize(), 0);
            }
            Set<String> ids = new LinkedHashSet<>();
            if ("superior".equals(relation)) {
                collectAllSuperiorIds(currentEmployeeId, ids, new HashSet<>());
            } else {
                List<String> subordinateIds = new ArrayList<>();
                collectAllSubordinateIds(currentEmployeeId, subordinateIds, new HashSet<>());
                ids.addAll(subordinateIds);
                ids.remove(currentEmployeeId);
            }
            if (ids.isEmpty()) {
                return new Page<>(dto.getPage(), dto.getPageSize(), 0);
            }
            relationIds = new ArrayList<>(ids);
        }

        Page<?> page = new Page<>(dto.getPage(), dto.getPageSize());
        IPage<EmployeeVO> result = employeeMapper.selectPageWithDept(
                page, dto.getKeyword(), dto.getDepartmentId(), dto.getStatus(),
                dto.getRoleId(), relationIds);

        // 填充每个员工的角色名称
        for (EmployeeVO vo : result.getRecords()) {
            if (vo.getUserId() != null) {
                List<SysUserRole> userRoles = userRoleMapper.selectList(
                        new QueryWrapper<SysUserRole>().eq("user_id", vo.getUserId()));
                List<String> roleNames = new ArrayList<>();
                for (SysUserRole ur : userRoles) {
                    SysRole role = roleMapper.selectById(ur.getRoleId());
                    if (role != null && role.getStatus() != null && role.getStatus() == 1) {
                        roleNames.add(role.getName());
                    }
                }
                vo.setRoleNames(roleNames);
            }
        }

        return result;
    }

    @Override
    public List<RoleOptionVO> roleOptions() {
        List<SysRole> roles = roleMapper.selectList(
                new QueryWrapper<SysRole>().eq("status", 1).orderByAsc("created_at"));
        List<RoleOptionVO> options = new ArrayList<>();
        for (SysRole role : roles) {
            if (role.getStatus() == null || role.getStatus() != 1) continue;
            RoleOptionVO option = new RoleOptionVO();
            option.setId(role.getId());
            option.setName(role.getName());
            options.add(option);
        }
        return options;
    }

    private String normalizeRelation(String relation) {
        if (relation == null || relation.isBlank()) return null;
        String value = relation.trim().toLowerCase(Locale.ROOT);
        if ("all".equals(value)) return null;
        if ("superior".equals(value) || "subordinate".equals(value)) return value;
        throw new BusinessException("不支持的员工关系筛选");
    }

    @Override
    public EmployeeVO getById(String id) {
        EmployeeVO vo = employeeMapper.selectByIdWithDept(id);
        if (vo == null) {
            throw new BusinessException("员工不存在");
        }

        // 入职日期取账号创建日期
        if (vo.getHireDate() == null || vo.getHireDate().isBlank()) {
            String createdAt = vo.getCreatedAt();
            if (createdAt != null && createdAt.length() >= 10) {
                vo.setHireDate(createdAt.substring(0, 10));
            }
        }

        // 填充角色 ID 列表，供前端编辑回显
        if (vo.getUserId() != null) {
            List<SysUserRole> userRoles = userRoleMapper.selectList(
                    new QueryWrapper<SysUserRole>().eq("user_id", vo.getUserId()));
            List<String> roleIds = new ArrayList<>();
            for (SysUserRole ur : userRoles) {
                roleIds.add(ur.getRoleId());
            }
            vo.setRoleIds(roleIds);
        }

        return vo;
    }

    @Override
    @Transactional
    public Map<String, String> create(EmployeeSaveDTO dto) {
        // 性别必填
        if (dto.getGender() == null) {
            throw new BusinessException("性别不能为空");
        }

        // 自动生成工号（同时作为登录用户名）
        String employeeNo = dto.getEmployeeNo() != null && !dto.getEmployeeNo().isBlank()
                ? dto.getEmployeeNo()
                : generateEmployeeNo();

        String now = LocalDateTime.now().format(DB_DT);

        // 1. 创建 sys_user（工号即登录名，默认密码）
        SysUser user = new SysUser();
        user.setId(TokenUtil.newUuid());
        user.setUsername(employeeNo);
        user.setPasswordHash(passwordEncoder.encode(defaultPassword));
        user.setIsActive(true);
        user.setFailedLoginCount(0);
        user.setCreatedAt(now);
        user.setUpdatedAt(now);
        userMapper.insert(user);

        // 2. 创建 sys_employee
        SysEmployee emp = new SysEmployee();
        emp.setId(TokenUtil.newUuid());
        emp.setUserId(user.getId());
        emp.setDepartmentId(dto.getDepartmentId());
        emp.setEmployeeNo(employeeNo);
        emp.setRealName(dto.getRealName());
        emp.setGender(dto.getGender());
        emp.setPhone(dto.getPhone());
        emp.setEmail(dto.getEmail());
        emp.setHireDate(now.substring(0, 10)); // 入职日期 = 创建当天
        emp.setPosition(dto.getPosition());
        emp.setStatus(1);
        emp.setCreatedAt(now);
        emp.setUpdatedAt(now);
        employeeMapper.insert(emp);

        // 3. 分配角色
        if (dto.getRoleIds() != null && !dto.getRoleIds().isEmpty()) {
            for (String roleId : dto.getRoleIds()) {
                SysUserRole ur = new SysUserRole();
                ur.setId(TokenUtil.newUuid());
                ur.setUserId(user.getId());
                ur.setRoleId(roleId);
                userRoleMapper.insert(ur);
            }
        }

        // 4. 设置直属上级
        if (dto.getSuperiorId() != null && !dto.getSuperiorId().isBlank()) {
            EmployeeReportRelation rel = new EmployeeReportRelation();
            rel.setId(TokenUtil.newUuid());
            rel.setSuperiorId(dto.getSuperiorId());
            rel.setSubordinateId(emp.getId());
            reportRelationMapper.insert(rel);
        }

        log.debug("员工创建成功: {} ({}), userId: {}", dto.getRealName(), employeeNo, user.getId());

        Map<String, String> result = new HashMap<>();
        result.put("userId", user.getId());
        result.put("employeeId", emp.getId());
        return result;
    }

    @Override
    @Transactional
    public void update(String id, EmployeeSaveDTO dto) {
        SysEmployee emp = employeeMapper.selectById(id);
        if (emp == null) {
            throw new BusinessException("员工不存在");
        }

        String now = LocalDateTime.now().format(DB_DT);

        // 工号变更时同步更新 sys_user.username
        if (dto.getEmployeeNo() != null && !dto.getEmployeeNo().equals(emp.getEmployeeNo())) {
            if (employeeMapper.selectCount(
                    new QueryWrapper<SysEmployee>()
                            .eq("employee_no", dto.getEmployeeNo())
                            .ne("id", id)) > 0) {
                throw new BusinessException("工号已存在");
            }
            emp.setEmployeeNo(dto.getEmployeeNo());
            SysUser user = userMapper.selectById(emp.getUserId());
            if (user != null) {
                user.setUsername(dto.getEmployeeNo());
                user.setUpdatedAt(now);
                userMapper.updateById(user);
            }
        }

        if (dto.getDepartmentId() != null) emp.setDepartmentId(dto.getDepartmentId());
        if (dto.getRealName() != null) emp.setRealName(dto.getRealName());
        if (dto.getGender() != null) emp.setGender(dto.getGender());
        if (dto.getPhone() != null) emp.setPhone(dto.getPhone());
        if (dto.getEmail() != null) emp.setEmail(dto.getEmail());
        if (dto.getPosition() != null) emp.setPosition(dto.getPosition());
        emp.setUpdatedAt(now);

        employeeMapper.updateById(emp);

        // 更新角色分配（先删后插）
        if (dto.getRoleIds() != null) {
            userRoleMapper.delete(new QueryWrapper<SysUserRole>().eq("user_id", emp.getUserId()));
            for (String roleId : dto.getRoleIds()) {
                SysUserRole ur = new SysUserRole();
                ur.setId(TokenUtil.newUuid());
                ur.setUserId(emp.getUserId());
                ur.setRoleId(roleId);
                userRoleMapper.insert(ur);
            }
        }

        // 更新直属上级（先删后插）
        if (dto.getSuperiorId() != null) {
            reportRelationMapper.delete(
                    new QueryWrapper<EmployeeReportRelation>().eq("subordinate_id", id));
            if (!dto.getSuperiorId().isBlank()) {
                EmployeeReportRelation rel = new EmployeeReportRelation();
                rel.setId(TokenUtil.newUuid());
                rel.setSuperiorId(dto.getSuperiorId());
                rel.setSubordinateId(id);
                reportRelationMapper.insert(rel);
            }
        }

        log.info("员工更新成功: {} ({})", emp.getRealName(), emp.getEmployeeNo());
    }

    @Override
    @Transactional
    public void delete(String id) {
        SysEmployee emp = employeeMapper.selectById(id);
        if (emp == null) {
            throw new BusinessException("员工不存在");
        }

        String now = LocalDateTime.now().format(DB_DT);

        // 软删除员工档案
        emp.setStatus(0);
        emp.setUpdatedAt(now);
        employeeMapper.updateById(emp);

        // 禁用登录账号
        SysUser user = userMapper.selectById(emp.getUserId());
        if (user != null) {
            user.setIsActive(false);
            user.setUpdatedAt(now);
            userMapper.updateById(user);
        }

        // 清除上下级汇报关系
        reportRelationMapper.delete(
                new QueryWrapper<EmployeeReportRelation>()
                        .eq("superior_id", id).or().eq("subordinate_id", id));

        log.info("员工离职: {} ({})", emp.getRealName(), emp.getEmployeeNo());
    }

    @Override
    public long countActive() {
        return employeeMapper.selectCount(
                new QueryWrapper<SysEmployee>().eq("status", 1));
    }

    // ==================== 下属查询 ====================

    @Override
    public List<EmployeeVO> getSubordinateTree(String superiorEmployeeId) {
        List<String> allIds = new ArrayList<>();
        collectAllSubordinateIds(superiorEmployeeId, allIds, new HashSet<>());
        if (allIds.isEmpty()) return List.of();

        List<SysEmployee> employees = employeeMapper.selectBatchIds(allIds);
        List<EmployeeVO> result = new ArrayList<>();
        for (SysEmployee emp : employees) {
            if (emp.getStatus() != null && emp.getStatus() == 1) {
                result.add(toSimpleVO(emp));
            }
        }
        return result;
    }

    @Override
    public List<String> getSubordinateIds(String superiorEmployeeId) {
        List<String> allIds = new ArrayList<>();
        collectAllSubordinateIds(superiorEmployeeId, allIds, new HashSet<>());
        return allIds;
    }

    @Override
    public List<String> getDirectSubordinateIds(String superiorEmployeeId) {
        List<EmployeeReportRelation> direct = reportRelationMapper.selectList(
                new QueryWrapper<EmployeeReportRelation>().eq("superior_id", superiorEmployeeId));
        return direct.stream()
                .map(EmployeeReportRelation::getSubordinateId)
                .collect(Collectors.toList());
    }

    @Override
    public List<String> getEmployeeIdsByDepartments(List<String> deptIds) {
        if (deptIds == null || deptIds.isEmpty()) return List.of();
        List<SysEmployee> employees = employeeMapper.selectList(
                new QueryWrapper<SysEmployee>()
                        .in("department_id", deptIds)
                        .eq("status", 1));
        return employees.stream()
                .map(SysEmployee::getId)
                .collect(Collectors.toList());
    }

    private void collectAllSubordinateIds(String superiorId, List<String> result, Set<String> visited) {
        if (!visited.add(superiorId)) return; // 防循环
        List<EmployeeReportRelation> direct = reportRelationMapper.selectList(
                new QueryWrapper<EmployeeReportRelation>().eq("superior_id", superiorId));
        for (EmployeeReportRelation r : direct) {
            String subordinateId = r.getSubordinateId();
            if (subordinateId != null && !visited.contains(subordinateId)) {
                result.add(subordinateId);
                collectAllSubordinateIds(subordinateId, result, visited);
            }
        }
    }

    private void collectAllSuperiorIds(String subordinateId, Set<String> result, Set<String> visited) {
        if (!visited.add(subordinateId)) return; // 防循环
        List<EmployeeReportRelation> direct = reportRelationMapper.selectList(
                new QueryWrapper<EmployeeReportRelation>().eq("subordinate_id", subordinateId));
        for (EmployeeReportRelation r : direct) {
            String superiorId = r.getSuperiorId();
            if (superiorId != null && !visited.contains(superiorId)) {
                result.add(superiorId);
                collectAllSuperiorIds(superiorId, result, visited);
            }
        }
    }

    private EmployeeVO toSimpleVO(SysEmployee emp) {
        EmployeeVO vo = new EmployeeVO();
        vo.setId(emp.getId());
        vo.setUserId(emp.getUserId());
        vo.setDepartmentId(emp.getDepartmentId());
        vo.setEmployeeNo(emp.getEmployeeNo());
        vo.setRealName(emp.getRealName());
        vo.setPosition(emp.getPosition());
        vo.setStatus(emp.getStatus());
        if (emp.getDepartmentId() != null) {
            SysDepartment dept = departmentMapper.selectById(emp.getDepartmentId());
            if (dept != null) vo.setDepartmentName(dept.getName());
        }
        return vo;
    }

    private String generateEmployeeNo() {
        SysEmployee latest = employeeMapper.selectOne(
                new QueryWrapper<SysEmployee>().orderByDesc("employee_no").last("LIMIT 1"));
        if (latest == null || latest.getEmployeeNo() == null) {
            return "EMP0001";
        }
        // 从 EMP0001 中提取数字部分递增
        String prev = latest.getEmployeeNo();
        if (prev.startsWith("EMP")) {
            try {
                int num = Integer.parseInt(prev.substring(3)) + 1;
                return String.format("EMP%04d", num);
            } catch (NumberFormatException ignored) {}
        }
        return "EMP" + TokenUtil.newUuid().substring(0, 4).toUpperCase();
    }
}
