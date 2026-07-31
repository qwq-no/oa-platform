package com.example.oa.system.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.utils.TokenUtil;
import com.example.oa.system.mapper.DepartmentMapper;
import com.example.oa.system.mapper.EmployeeMapper;
import com.example.oa.system.pojo.dto.DepartmentSaveDTO;
import com.example.oa.system.pojo.entity.SysDepartment;
import com.example.oa.system.pojo.entity.SysEmployee;
import com.example.oa.system.pojo.vo.DepartmentVO;
import com.example.oa.system.service.DepartmentService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
public class DepartmentServiceImpl implements DepartmentService {

    private static final DateTimeFormatter DB_DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final DepartmentMapper departmentMapper;
    private final EmployeeMapper employeeMapper;

    public DepartmentServiceImpl(DepartmentMapper departmentMapper, EmployeeMapper employeeMapper) {
        this.departmentMapper = departmentMapper;
        this.employeeMapper = employeeMapper;
    }

    @Override
    public List<DepartmentVO> tree() {
        // 包含正常(1)和停用(0)的部门，排除已删除(-1)
        List<SysDepartment> all = departmentMapper.selectList(
                new QueryWrapper<SysDepartment>().in("status", 0, 1).orderByAsc("sort_order"));
        return buildTree(all, null);
    }

    @Override
    public List<DepartmentVO> disabledList() {
        List<SysDepartment> all = departmentMapper.selectList(
                new QueryWrapper<SysDepartment>().eq("status", 0).orderByAsc("sort_order"));
        List<DepartmentVO> result = new ArrayList<>();
        for (SysDepartment d : all) {
            result.add(toVo(d));
        }
        return result;
    }

    @Override
    public DepartmentVO getById(String id) {
        SysDepartment dept = departmentMapper.selectById(id);
        if (dept == null) throw new BusinessException("部门不存在");
        return toVo(dept);
    }

    @Override
    @Transactional
    public void create(DepartmentSaveDTO dto) {
        String now = LocalDateTime.now().format(DB_DT);
        SysDepartment dept = new SysDepartment();
        dept.setId(TokenUtil.newUuid());
        dept.setName(dto.getName());
        dept.setParentId(dto.getParentId());
        dept.setSortOrder(dto.getSortOrder() != null ? dto.getSortOrder() : 0);
        dept.setManagerId(dto.getManagerId());
        dept.setStatus(1);
        dept.setCreatedAt(now);
        dept.setUpdatedAt(now);
        departmentMapper.insert(dept);

        log.info("部门创建成功: {}", dto.getName());
    }

    @Override
    @Transactional
    public void update(String id, DepartmentSaveDTO dto) {
        SysDepartment dept = departmentMapper.selectById(id);
        if (dept == null) throw new BusinessException("部门不存在");

        String now = LocalDateTime.now().format(DB_DT);
        if (dto.getName() != null) dept.setName(dto.getName());
        if (dto.getParentId() != null) dept.setParentId(dto.getParentId());
        if (dto.getSortOrder() != null) dept.setSortOrder(dto.getSortOrder());
        if (dto.getManagerId() != null) dept.setManagerId(dto.getManagerId());
        dept.setUpdatedAt(now);
        departmentMapper.updateById(dept);

        log.info("部门更新成功: {}", dept.getName());
    }

    // ================= 停用 =================
    @Override
    @Transactional
    public void disable(String id) {
        SysDepartment dept = departmentMapper.selectById(id);
        if (dept == null) throw new BusinessException("部门不存在");

        // 检查子部门
        if (departmentMapper.selectCount(
                new QueryWrapper<SysDepartment>().eq("parent_id", id).eq("status", 1)) > 0) {
            throw new BusinessException("该部门下还有正常子部门，请先停用子部门");
        }

        // 检查是否有在职员工
        if (employeeMapper.selectCount(
                new QueryWrapper<SysEmployee>().eq("department_id", id).eq("status", 1)) > 0) {
            throw new BusinessException("该部门下还有在职员工，无法停用");
        }

        String now = LocalDateTime.now().format(DB_DT);
        dept.setStatus(0);
        dept.setUpdatedAt(now);
        departmentMapper.updateById(dept);

        log.info("部门停用: {}", dept.getName());
    }

    // ================= 恢复 =================
    @Override
    @Transactional
    public void restore(String id) {
        SysDepartment dept = departmentMapper.selectById(id);
        if (dept == null) throw new BusinessException("部门不存在");
        if (dept.getStatus() != 0) throw new BusinessException("该部门不是停用状态");

        String now = LocalDateTime.now().format(DB_DT);
        dept.setStatus(1);
        dept.setUpdatedAt(now);
        departmentMapper.updateById(dept);

        log.info("部门恢复: {}", dept.getName());
    }

    // ================= 删除（标记删除） =================
    @Override
    @Transactional
    public void delete(String id) {
        SysDepartment dept = departmentMapper.selectById(id);
        if (dept == null) throw new BusinessException("部门不存在");

        // 检查子部门
        if (departmentMapper.selectCount(
                new QueryWrapper<SysDepartment>().eq("parent_id", id).in("status", 0, 1)) > 0) {
            throw new BusinessException("该部门下还有子部门，无法删除");
        }

        // 检查是否有在职员工
        if (employeeMapper.selectCount(
                new QueryWrapper<SysEmployee>().eq("department_id", id).eq("status", 1)) > 0) {
            throw new BusinessException("该部门下还有在职员工，无法删除");
        }

        String now = LocalDateTime.now().format(DB_DT);
        dept.setStatus(-1);
        dept.setDeletedAt(now);
        dept.setUpdatedAt(now);
        departmentMapper.updateById(dept);

        log.info("部门删除: {}", dept.getName());
    }

    // ==================== 部门员工查询（供通知推送） ====================

    @Override
    public List<String> getEmployeeUserIds(String departmentId) {
        // 递归收集该部门及所有子部门ID
        Set<String> deptIds = new HashSet<>();
        collectDeptIds(departmentId, deptIds);

        // 查这些部门下的在职员工
        List<SysEmployee> employees = employeeMapper.selectList(
                new QueryWrapper<SysEmployee>()
                        .in("department_id", deptIds)
                        .eq("status", 1));

        return employees.stream()
                .map(SysEmployee::getUserId)
                .filter(uid -> uid != null && !uid.isBlank())
                .collect(Collectors.toList());
    }

    private void collectDeptIds(String deptId, Set<String> result) {
        if (!result.add(deptId)) return; // 防循环
        List<SysDepartment> children = departmentMapper.selectList(
                new QueryWrapper<SysDepartment>().eq("parent_id", deptId).in("status", 0, 1));
        for (SysDepartment child : children) {
            collectDeptIds(child.getId(), result);
        }
    }

    // ==================== 子部门 ID 列表 ====================

    @Override
    public List<String> getSubDeptIds(String departmentId) {
        Set<String> ids = new HashSet<>();
        collectDeptIds(departmentId, ids);
        return new ArrayList<>(ids);
    }

    // ==================== 我的部门树（供通知发布） ====================

    @Override
    public List<DepartmentVO> myTree(String employeeId) {
        if (employeeId == null || employeeId.isBlank()) {
            log.info("myTree: employeeId is null/blank");
            return List.of();
        }

        // 1. 查员工所在部门
        SysEmployee emp = employeeMapper.selectById(employeeId);
        if (emp == null || emp.getDepartmentId() == null || emp.getDepartmentId().isBlank()) {
            log.info("myTree: emp not found or deptId blank, emp={}, deptId={}",
                    emp != null, emp != null ? emp.getDepartmentId() : "N/A");
            return List.of();
        }

        // 2. 递归收集该部门及所有子部门 ID
        Set<String> deptIds = new HashSet<>();
        collectDeptIds(emp.getDepartmentId(), deptIds);

        // 3. 查询所有非删除部门，只保留在当前部门树内的
        List<SysDepartment> all = departmentMapper.selectList(
                new QueryWrapper<SysDepartment>().in("status", 0, 1).orderByAsc("sort_order"));
        List<SysDepartment> filtered = new ArrayList<>();
        for (SysDepartment d : all) {
            if (deptIds.contains(d.getId())) {
                filtered.add(d);
            }
        }

        log.info("myTree: deptId={}, allDepts={}, filtered={}, deptIds={}",
                emp.getDepartmentId(), all.size(), filtered.size(), deptIds);

        // 4. 以当前员工部门为根构建树（先加根节点，再递归子节点）
        SysDepartment rootDept = departmentMapper.selectById(emp.getDepartmentId());
        if (rootDept == null) {
            log.info("myTree: root dept not found for id={}", emp.getDepartmentId());
            return List.of();
        }
        DepartmentVO rootVo = toVo(rootDept);
        rootVo.setChildren(buildTree(filtered, rootDept.getId()));
        log.info("myTree result: 1 root + {} children", rootVo.getChildren() != null ? rootVo.getChildren().size() : 0);
        return List.of(rootVo);
    }

    // ---- helpers ----
    private List<DepartmentVO> buildTree(List<SysDepartment> all, String parentId) {
        List<DepartmentVO> tree = new ArrayList<>();
        for (SysDepartment d : all) {
            boolean match = (parentId == null && (d.getParentId() == null || d.getParentId().isEmpty() || "0".equals(d.getParentId())))
                    || (parentId != null && parentId.equals(d.getParentId()));
            if (!match) continue;

            DepartmentVO vo = toVo(d);
            vo.setChildren(buildTree(all, d.getId()));
            tree.add(vo);
        }
        return tree;
    }

    private DepartmentVO toVo(SysDepartment d) {
        DepartmentVO vo = new DepartmentVO();
        vo.setId(d.getId());
        vo.setName(d.getName());
        vo.setParentId(d.getParentId());
        vo.setSortOrder(d.getSortOrder());
        vo.setManagerId(d.getManagerId());
        vo.setStatus(d.getStatus());
        if (d.getManagerId() != null) {
            SysEmployee mgr = employeeMapper.selectById(d.getManagerId());
            if (mgr != null) vo.setManagerName(mgr.getRealName());
        }
        return vo;
    }
}
