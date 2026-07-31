package com.example.oa.business.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.example.oa.business.feign.DepartmentFeignClient;
import com.example.oa.business.feign.EmployeeFeignClient;
import com.example.oa.business.mapper.AttendanceRecordMapper;
import com.example.oa.business.mapper.AttendanceTimeConfigMapper;
import com.example.oa.business.mapper.LeaveRequestMapper;
import com.example.oa.business.mapper.NotificationMapper;
import com.example.oa.business.pojo.dto.DepartmentInternalDTO;
import com.example.oa.business.pojo.dto.EmployeeInternalDTO;
import com.example.oa.business.pojo.entity.AttendanceRecord;
import com.example.oa.business.pojo.entity.AttendanceTimeConfig;
import com.example.oa.business.pojo.entity.LeaveRequest;
import com.example.oa.business.pojo.entity.Notification;
import com.example.oa.business.service.DashboardService;
import com.example.oa.common.result.Result;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 看板服务 — 按当前用户部门树范围统计数据。
 * <p>
 * 出勤率：应出勤 = 部门树在职员工 - 当日请假；达标 = 所有考勤时段全部打卡。
 * 请假统计仅限直属下属。无部门（如 admin）展示全公司数据。
 */
@Slf4j
@Service
public class DashboardServiceImpl implements DashboardService {

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private final AttendanceRecordMapper attendanceRecordMapper;
    private final LeaveRequestMapper leaveRequestMapper;
    private final NotificationMapper notificationMapper;
    private final AttendanceTimeConfigMapper timeConfigMapper;
    private final EmployeeFeignClient employeeFeignClient;
    private final DepartmentFeignClient departmentFeignClient;

    public DashboardServiceImpl(AttendanceRecordMapper attendanceRecordMapper,
                                LeaveRequestMapper leaveRequestMapper,
                                NotificationMapper notificationMapper,
                                AttendanceTimeConfigMapper timeConfigMapper,
                                EmployeeFeignClient employeeFeignClient,
                                DepartmentFeignClient departmentFeignClient) {
        this.attendanceRecordMapper = attendanceRecordMapper;
        this.leaveRequestMapper = leaveRequestMapper;
        this.notificationMapper = notificationMapper;
        this.timeConfigMapper = timeConfigMapper;
        this.employeeFeignClient = employeeFeignClient;
        this.departmentFeignClient = departmentFeignClient;
    }

    @Override
    public Map<String, Object> summary(String employeeId) {
        String today = LocalDate.now().format(DATE_FMT);
        Map<String, Object> data = new LinkedHashMap<>();

        // —— 确定数据范围：部门树内员工 ——
        String deptId = getEmployeeDepartment(employeeId);
        List<String> subDeptIds;
        List<String> deptEmployeeIds;

        if (deptId == null || deptId.isBlank()) {
            // 无部门（如 admin）→ 全公司
            subDeptIds = List.of();
            deptEmployeeIds = getAllActiveEmployeeIds();
        } else {
            subDeptIds = getSubDeptIds(deptId);
            deptEmployeeIds = getEmployeeIds(subDeptIds);
        }

        // —— 在职员工数 ——
        data.put("employeeCount", deptEmployeeIds.size());

        // —— 所辖部门数 ——
        data.put("departmentCount", subDeptIds.size());

        // —— 今日出勤率 ——
        data.put("todayAttendance", calcAttendanceRate(today, deptEmployeeIds));

        // —— 待审批请假（仅直属下属） ——
        List<String> directSubIds = getDirectSubordinates(employeeId);
        data.put("pendingLeaveCount", (int) countPendingLeaves(directSubIds));

        // —— 近7天出勤趋势 ——
        data.put("trend", calc7DayTrend(deptEmployeeIds));

        // —— 请假状态分布（仅直属下属） ——
        data.put("leaveDistribution", calcLeaveDistribution(directSubIds));

        // —— 最近通知 ——
        data.put("recentNotices", getRecentNotices());

        return data;
    }

    // ==================== 出勤率 ====================

    private Map<String, Object> calcAttendanceRate(String date, List<String> deptEmployeeIds) {
        List<AttendanceTimeConfig> configs = timeConfigMapper.selectList(
                new QueryWrapper<AttendanceTimeConfig>().eq("status", 1).orderByAsc("sort_order"));
        int totalConfigs = configs.size();

        Set<String> onLeaveIds = getOnLeaveEmployeeIds(date, deptEmployeeIds);
        Set<String> shouldAttend = new LinkedHashSet<>(deptEmployeeIds);
        shouldAttend.removeAll(onLeaveIds);

        int attended = 0;
        for (String empId : shouldAttend) {
            long recordCount = attendanceRecordMapper.selectCount(
                    new QueryWrapper<AttendanceRecord>()
                            .eq("employee_id", empId)
                            .eq("check_in_date", date));
            if (recordCount >= totalConfigs) attended++;
        }

        int total = shouldAttend.size();
        int rate = total > 0 ? (int) (((double) attended / total) * 100) : 0;

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", total);
        result.put("attended", attended);
        result.put("onLeave", onLeaveIds.size());
        result.put("rate", rate);
        return result;
    }

    private Set<String> getOnLeaveEmployeeIds(String date, List<String> deptEmployeeIds) {
        if (deptEmployeeIds.isEmpty()) return Set.of();
        List<LeaveRequest> leaves = leaveRequestMapper.selectList(
                new QueryWrapper<LeaveRequest>()
                        .in("employee_id", deptEmployeeIds)
                        .eq("status", "approved")
                        .le("start_date", date)
                        .ge("end_date", date));
        return leaves.stream().map(LeaveRequest::getEmployeeId).collect(Collectors.toSet());
    }

    // ==================== 7天趋势 ====================

    private List<Map<String, Object>> calc7DayTrend(List<String> deptEmployeeIds) {
        List<Map<String, Object>> trend = new ArrayList<>();
        LocalDate today = LocalDate.now();
        for (int i = 6; i >= 0; i--) {
            String date = today.minusDays(i).format(DATE_FMT);
            Map<String, Object> dayRate = calcAttendanceRate(date, deptEmployeeIds);
            Map<String, Object> point = new LinkedHashMap<>();
            point.put("date", date.substring(5)); // MM-DD
            point.put("rate", dayRate.get("rate"));
            point.put("attended", dayRate.get("attended"));
            point.put("total", dayRate.get("total"));
            trend.add(point);
        }
        return trend;
    }

    // ==================== 直属下属请假 ====================

    private Map<String, Integer> calcLeaveDistribution(List<String> directSubIds) {
        Map<String, Integer> dist = new LinkedHashMap<>();
        dist.put("pending", 0);
        dist.put("approved", 0);
        dist.put("rejected", 0);
        if (directSubIds.isEmpty()) return dist;

        List<LeaveRequest> all = leaveRequestMapper.selectList(
                new QueryWrapper<LeaveRequest>().in("employee_id", directSubIds));
        for (LeaveRequest lr : all) {
            dist.merge(lr.getStatus(), 1, Integer::sum);
        }
        return dist;
    }

    private long countPendingLeaves(List<String> directSubIds) {
        if (directSubIds.isEmpty()) return 0;
        return leaveRequestMapper.selectCount(
                new QueryWrapper<LeaveRequest>()
                        .in("employee_id", directSubIds)
                        .eq("status", "pending"));
    }

    // ==================== 最近通知 ====================

    private List<Map<String, Object>> getRecentNotices() {
        List<Map<String, Object>> notices = new ArrayList<>();
        try {
            List<Notification> list = notificationMapper.selectList(
                    new QueryWrapper<Notification>()
                            .eq("status", 1)
                            .orderByDesc("publish_time")
                            .last("LIMIT 5"));
            for (Notification n : list) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("id", n.getId());
                item.put("title", n.getTitle());
                String pt = n.getPublishTime();
                item.put("publishTime", pt != null && pt.length() >= 16 ? pt.substring(5, 16) : (pt != null ? pt : ""));
                notices.add(item);
            }
        } catch (Exception e) {
            log.warn("Dashboard 查通知失败: {}", e.getMessage());
        }
        return notices;
    }

    // ==================== Feign 辅助 ====================

    private String getEmployeeDepartment(String employeeId) {
        if (employeeId == null || employeeId.isBlank()) return null;
        try {
            Result<EmployeeInternalDTO> r = employeeFeignClient.getById(employeeId);
            if (r != null && r.getData() != null) return r.getData().getDepartmentId();
        } catch (Exception e) {
            log.warn("Feign 查员工部门失败: {}", e.getMessage());
        }
        return null;
    }

    private List<String> getSubDeptIds(String deptId) {
        try {
            Result<List<String>> r = departmentFeignClient.getSubDeptIds(deptId);
            if (r != null && r.getData() != null) return r.getData();
        } catch (Exception e) {
            log.warn("Feign 查子部门失败: {}", e.getMessage());
        }
        return List.of();
    }

    private List<String> getEmployeeIds(List<String> deptIds) {
        if (deptIds.isEmpty()) return List.of();
        try {
            Result<List<String>> r = employeeFeignClient.getEmployeeIdsByDepts(deptIds);
            if (r != null && r.getData() != null) return r.getData();
        } catch (Exception e) {
            log.warn("Feign 查部门员工失败: {}", e.getMessage());
        }
        return List.of();
    }

    private List<String> getAllActiveEmployeeIds() {
        try {
            Result<List<DepartmentInternalDTO>> r = departmentFeignClient.listAll();
            if (r != null && r.getData() != null) {
                List<String> allDeptIds = new ArrayList<>();
                collectDeptIds(r.getData(), allDeptIds);
                return getEmployeeIds(allDeptIds);
            }
        } catch (Exception e) {
            log.warn("Feign 查全公司部门失败: {}", e.getMessage());
        }
        return List.of();
    }

    private void collectDeptIds(List<DepartmentInternalDTO> tree, List<String> result) {
        for (DepartmentInternalDTO d : tree) {
            result.add(d.getId());
            if (d.getChildren() != null) collectDeptIds(d.getChildren(), result);
        }
    }

    private List<String> getDirectSubordinates(String employeeId) {
        if (employeeId == null || employeeId.isBlank()) return List.of();
        try {
            Result<List<String>> r = employeeFeignClient.getDirectSubordinateIds(employeeId);
            if (r != null && r.getData() != null) return r.getData();
        } catch (Exception e) {
            log.warn("Feign 查直属下属失败: {}", e.getMessage());
        }
        return List.of();
    }
}
