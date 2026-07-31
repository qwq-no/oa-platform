package com.example.oa.business.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.oa.business.feign.DepartmentFeignClient;
import com.example.oa.business.feign.EmployeeFeignClient;
import com.example.oa.business.mapper.LeaveRequestMapper;
import com.example.oa.business.pojo.dto.DepartmentInternalDTO;
import com.example.oa.business.pojo.dto.EmployeeInternalDTO;
import com.example.oa.business.pojo.dto.LeaveApplyDTO;
import com.example.oa.business.pojo.dto.LeaveApproveDTO;
import com.example.oa.business.pojo.entity.LeaveRequest;
import com.example.oa.business.service.LeaveService;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.exception.PermissionDeniedException;
import com.example.oa.common.result.Result;
import com.example.oa.common.utils.TokenUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
public class LeaveServiceImpl implements LeaveService {

    private static final DateTimeFormatter DB_DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final LeaveRequestMapper leaveRequestMapper;
    private final EmployeeFeignClient employeeFeignClient;
    private final DepartmentFeignClient departmentFeignClient;

    public LeaveServiceImpl(LeaveRequestMapper leaveRequestMapper,
                            EmployeeFeignClient employeeFeignClient,
                            DepartmentFeignClient departmentFeignClient) {
        this.leaveRequestMapper = leaveRequestMapper;
        this.employeeFeignClient = employeeFeignClient;
        this.departmentFeignClient = departmentFeignClient;
    }

    @Override
    @Transactional
    public void apply(String employeeId, LeaveApplyDTO dto) {
        // 通过 Feign 查员工所属部门
        String departmentId = null;
        try {
            Result<EmployeeInternalDTO> r = employeeFeignClient.getById(employeeId);
            if (r != null && r.getData() != null) {
                departmentId = r.getData().getDepartmentId();
            }
        } catch (Exception e) {
            log.warn("Feign 查员工失败，departId 留空: {}", e.getMessage());
        }

        String now = LocalDateTime.now().format(DB_DT);
        LeaveRequest leave = new LeaveRequest();
        leave.setId(TokenUtil.newUuid());
        leave.setEmployeeId(employeeId);
        leave.setDepartmentId(departmentId);
        leave.setLeaveType(dto.getLeaveType());
        leave.setStartDate(dto.getStartDate());
        leave.setEndDate(dto.getEndDate());
        // 计算请假天数（含头尾）
        long duration = java.time.temporal.ChronoUnit.DAYS.between(
                java.time.LocalDate.parse(dto.getStartDate()),
                java.time.LocalDate.parse(dto.getEndDate())) + 1;
        leave.setDurationDays((double) duration);
        leave.setReason(dto.getReason());
        leave.setStatus("pending");
        leave.setCreatedAt(now);
        leave.setUpdatedAt(now);
        leaveRequestMapper.insert(leave);

        log.info("请假申请成功: employeeId={}, type={}, {}~{}, {}天",
                employeeId, dto.getLeaveType(), dto.getStartDate(), dto.getEndDate(), duration);
    }

    @Override
    public IPage<LeaveRequest> myList(String employeeId, String status, int page, int pageSize) {
        QueryWrapper<LeaveRequest> qw = new QueryWrapper<LeaveRequest>()
                .eq("employee_id", employeeId)
                .eq(status != null && !status.isBlank(), "status", status)
                .orderByDesc("created_at");
        return leaveRequestMapper.selectPage(new Page<>(page, pageSize), qw);
    }

    @Override
    public IPage<LeaveRequest> pendingList(String employeeId, int page, int pageSize) {
        // 查直属下属 ID 列表
        List<String> directSubIds = List.of();
        if (employeeId != null && !employeeId.isBlank()) {
            try {
                Result<List<String>> r = employeeFeignClient.getDirectSubordinateIds(employeeId);
                if (r != null && r.getData() != null) {
                    directSubIds = r.getData();
                }
            } catch (Exception e) {
                log.warn("Feign 查直属下属失败: {}", e.getMessage());
            }
        }

        if (directSubIds.isEmpty()) {
            // 无下属 → 返回空页
            return new Page<>(page, pageSize);
        }

        QueryWrapper<LeaveRequest> qw = new QueryWrapper<LeaveRequest>()
                .in("employee_id", directSubIds)
                .eq("status", "pending")
                .orderByAsc("created_at");
        return leaveRequestMapper.selectPage(new Page<>(page, pageSize), qw);
    }

    @Override
    @Transactional
    public void approve(String leaveId, String approverEmployeeId, LeaveApproveDTO dto) {
        LeaveRequest leave = leaveRequestMapper.selectById(leaveId);
        if (leave == null) throw new BusinessException("请假申请不存在");
        if (!"pending".equals(leave.getStatus())) throw new BusinessException("该申请已处理");

        // 校验权限：审批人必须是申请人的直属上级
        if (approverEmployeeId != null && !approverEmployeeId.isBlank()) {
            try {
                Result<List<String>> r = employeeFeignClient.getDirectSubordinateIds(approverEmployeeId);
                List<String> directSubIds = (r != null && r.getData() != null) ? r.getData() : List.of();
                if (!directSubIds.contains(leave.getEmployeeId())) {
                    throw new PermissionDeniedException("只能审批直属下属的请假");
                }
            } catch (PermissionDeniedException e) {
            throw e;
            } catch (Exception e) {
                log.warn("Feign 校验直属上级失败: {}", e.getMessage());
                throw new BusinessException("审批校验失败，请重试");
            }
        }

        String now = LocalDateTime.now().format(DB_DT);
        leave.setStatus(dto.getApproved() != null && dto.getApproved() ? "approved" : "rejected");
        leave.setApproverId(approverEmployeeId);
        leave.setApproveTime(now);
        leave.setApproveComment(dto.getComment());
        leave.setUpdatedAt(now);
        leaveRequestMapper.updateById(leave);

        log.info("请假审批: leaveId={}, result={}, approverId={}",
                leaveId, leave.getStatus(), approverEmployeeId);
    }

    @Override
    public IPage<Map<String, Object>> approvedList(int scope, String employeeId, String month,
                                                    String leaveType, int page, int pageSize) {
        QueryWrapper<LeaveRequest> qw = new QueryWrapper<>();
        qw.eq("status", "approved");

        // 月份筛选（交集）：请假区间与月份有交集
        if (month != null && !month.isBlank()) {
            YearMonth ym = YearMonth.parse(month);
            String firstDay = ym.atDay(1).toString();        // yyyy-MM-01
            String lastDay = ym.atEndOfMonth().toString();    // yyyy-MM-最后一天
            qw.le("start_date", lastDay);
            qw.ge("end_date", firstDay);
        }

        // 类型筛选（交集）
        if (leaveType != null && !leaveType.isBlank()) {
            qw.eq("leave_type", leaveType);
        }

        // scope 控制数据范围
        Set<String> allowedEmployeeIds = resolveEmployeeIdsByScope(scope, employeeId);
        if (allowedEmployeeIds != null) {
            if (allowedEmployeeIds.isEmpty()) {
                return new Page<>(page, pageSize, 0);
            }
            qw.in("employee_id", allowedEmployeeIds);
        }

        qw.orderByAsc("start_date");
        IPage<LeaveRequest> result = leaveRequestMapper.selectPage(new Page<>(page, pageSize), qw);
        List<LeaveRequest> records = result.getRecords();

        // 批量查员工姓名和部门名
        Map<String, String> nameMap = batchFetchEmployeeNames(
                records.stream().map(LeaveRequest::getEmployeeId).collect(Collectors.toSet()));
        Map<String, String> deptMap = batchFetchDepartmentNames(
                records.stream().map(LeaveRequest::getDepartmentId).filter(Objects::nonNull).collect(Collectors.toSet()));

        // 转换为 Map 列表
        List<Map<String, Object>> mapList = records.stream().map(lr -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", lr.getId());
            m.put("employeeId", lr.getEmployeeId());
            m.put("employeeName", nameMap.getOrDefault(lr.getEmployeeId(), ""));
            m.put("departmentId", lr.getDepartmentId());
            m.put("departmentName", deptMap.getOrDefault(lr.getDepartmentId(), ""));
            m.put("leaveType", lr.getLeaveType());
            m.put("startDate", lr.getStartDate());
            m.put("endDate", lr.getEndDate());
            m.put("durationDays", lr.getDurationDays());
            m.put("reason", lr.getReason());
            m.put("status", lr.getStatus());
            m.put("approverId", lr.getApproverId());
            m.put("approveTime", lr.getApproveTime());
            m.put("approveComment", lr.getApproveComment());
            m.put("createdAt", lr.getCreatedAt());
            return m;
        }).collect(Collectors.toList());

        IPage<Map<String, Object>> mapPage = new Page<>(page, pageSize, result.getTotal());
        mapPage.setRecords(mapList);
        return mapPage;
    }

    /**
     * 根据 scope 确定可见的员工 ID 集合。
     * scope=1 → 仅自身
     * scope=2 → 当前员工所在部门及子部门的所有员工
     * scope=3 → 全公司（返回 null）
     */
    private Set<String> resolveEmployeeIdsByScope(int scope, String employeeId) {
        try {
            if (scope == 1) {
                return Set.of(employeeId);
            }

            if (scope == 2) {
                Result<EmployeeInternalDTO> empR = employeeFeignClient.getById(employeeId);
                if (empR == null || empR.getData() == null || empR.getData().getDepartmentId() == null) {
                    log.warn("查员工部门失败或无部门: employeeId={}", employeeId);
                    return Set.of(employeeId);
                }
                String myDeptId = empR.getData().getDepartmentId();
                return resolveDeptEmployeeIds(myDeptId);
            }

            if (scope == 3) {
                return null; // 全公司
            }

            return Set.of(employeeId);
        } catch (Exception e) {
            log.warn("解析员工范围失败, fallback 到仅个人: {}", e.getMessage());
            return Set.of(employeeId);
        }
    }

    private Set<String> resolveDeptEmployeeIds(String deptId) {
        try {
            Result<List<String>> subDeptR = departmentFeignClient.getSubDeptIds(deptId);
            List<String> deptIds = new ArrayList<>();
            deptIds.add(deptId);
            if (subDeptR != null && subDeptR.getData() != null) {
                deptIds.addAll(subDeptR.getData());
            }

            Result<List<String>> empR = employeeFeignClient.getEmployeeIdsByDepts(deptIds);
            if (empR != null && empR.getData() != null) {
                return new LinkedHashSet<>(empR.getData());
            }
        } catch (Exception e) {
            log.warn("查部门员工失败: deptId={}, msg={}", deptId, e.getMessage());
        }
        return Collections.emptySet();
    }

    private Map<String, String> batchFetchEmployeeNames(Set<String> empIds) {
        Map<String, String> nameMap = new LinkedHashMap<>();
        if (empIds.isEmpty()) return nameMap;

        for (String eid : empIds) {
            if (eid == null || eid.isBlank()) continue;
            try {
                Result<EmployeeInternalDTO> r = employeeFeignClient.getById(eid);
                if (r != null && r.getData() != null) {
                    nameMap.put(eid, r.getData().getRealName());
                }
            } catch (Exception e) {
                log.debug("查员工姓名失败: employeeId={}, msg={}", eid, e.getMessage());
            }
        }
        return nameMap;
    }

    private Map<String, String> batchFetchDepartmentNames(Set<String> deptIds) {
        Map<String, String> deptMap = new LinkedHashMap<>();
        if (deptIds.isEmpty()) return deptMap;

        for (String did : deptIds) {
            if (did == null || did.isBlank()) continue;
            try {
                Result<DepartmentInternalDTO> r = departmentFeignClient.getById(did);
                if (r != null && r.getData() != null) {
                    deptMap.put(did, r.getData().getName());
                }
            } catch (Exception e) {
                log.debug("查部门名失败: deptId={}, msg={}", did, e.getMessage());
            }
        }
        return deptMap;
    }
}
