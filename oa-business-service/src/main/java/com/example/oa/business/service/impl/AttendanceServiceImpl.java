package com.example.oa.business.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.oa.business.feign.DepartmentFeignClient;
import com.example.oa.business.feign.EmployeeFeignClient;
import com.example.oa.business.mapper.AttendanceRecordMapper;
import com.example.oa.business.mapper.AttendanceTimeConfigMapper;
import com.example.oa.business.pojo.dto.EmployeeInternalDTO;
import com.example.oa.business.pojo.entity.AttendanceRecord;
import com.example.oa.business.pojo.entity.AttendanceTimeConfig;
import com.example.oa.business.service.AttendanceService;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.result.Result;
import com.example.oa.common.utils.TokenUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
public class AttendanceServiceImpl implements AttendanceService {

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final AttendanceRecordMapper attendanceRecordMapper;
    private final AttendanceTimeConfigMapper timeConfigMapper;
    private final EmployeeFeignClient employeeFeignClient;
    private final DepartmentFeignClient departmentFeignClient;

    public AttendanceServiceImpl(AttendanceRecordMapper attendanceRecordMapper,
                                  AttendanceTimeConfigMapper timeConfigMapper,
                                  EmployeeFeignClient employeeFeignClient,
                                  DepartmentFeignClient departmentFeignClient) {
        this.attendanceRecordMapper = attendanceRecordMapper;
        this.timeConfigMapper = timeConfigMapper;
        this.employeeFeignClient = employeeFeignClient;
        this.departmentFeignClient = departmentFeignClient;
    }

    @Override
    @Transactional
    public Map<String, Object> checkIn(String employeeId, String ip) {
        String today = LocalDate.now().format(DATE_FMT);
        LocalTime now = LocalTime.now();

        // 查所有活跃时间段，按 sort_order 排序
        List<AttendanceTimeConfig> configs = timeConfigMapper.selectList(
                new QueryWrapper<AttendanceTimeConfig>()
                        .eq("status", 1)
                        .orderByAsc("sort_order"));

        // 找当前时间落在哪个窗口
        AttendanceTimeConfig matched = null;
        for (AttendanceTimeConfig cfg : configs) {
            LocalTime start = LocalTime.parse(cfg.getStartTime());
            LocalTime end = LocalTime.parse(cfg.getEndTime());
            if (!now.isBefore(start) && !now.isAfter(end)) {
                matched = cfg;
                break;
            }
        }

        if (matched == null) {
            throw new BusinessException("当前不在任何签到时段内");
        }

        // 该时段是否已打卡
        if (attendanceRecordMapper.selectCount(
                new QueryWrapper<AttendanceRecord>()
                        .eq("employee_id", employeeId)
                        .eq("check_in_date", today)
                        .eq("time_config_id", matched.getId())) > 0) {
            throw new BusinessException("该时段已签到");
        }

        String nowStr = LocalDateTime.now().format(TIME_FMT);
        AttendanceRecord record = new AttendanceRecord();
        record.setId(TokenUtil.newUuid());
        record.setEmployeeId(employeeId);
        record.setTimeConfigId(matched.getId());
        record.setCheckInDate(today);
        record.setCheckInTime(nowStr);
        record.setCheckInType("normal");
        record.setCheckInIp(ip);
        record.setCreatedAt(nowStr);
        attendanceRecordMapper.insert(record);

        log.info("签到成功: employeeId={}, window={} ({} - {}), ip={}",
                employeeId, matched.getLabel(), matched.getStartTime(), matched.getEndTime(), ip);

        Map<String, Object> result = new HashMap<>();
        result.put("type", "normal");
        result.put("time", nowStr);
        result.put("label", matched.getLabel());
        return result;
    }

    @Override
    public Map<String, Object> today(String employeeId) {
        String today = LocalDate.now().format(DATE_FMT);
        LocalTime now = LocalTime.now();

        // 查所有活跃时间段
        List<AttendanceTimeConfig> configs = timeConfigMapper.selectList(
                new QueryWrapper<AttendanceTimeConfig>()
                        .eq("status", 1)
                        .orderByAsc("sort_order"));

        // 找当前窗口和下一窗口
        AttendanceTimeConfig currentWindow = null;
        AttendanceTimeConfig nextWindow = null;
        boolean foundCurrent = false;

        for (AttendanceTimeConfig cfg : configs) {
            LocalTime start = LocalTime.parse(cfg.getStartTime());
            LocalTime end = LocalTime.parse(cfg.getEndTime());

            if (!foundCurrent && !now.isBefore(start) && !now.isAfter(end)) {
                currentWindow = cfg;
                foundCurrent = true;
            } else if (foundCurrent && nextWindow == null) {
                nextWindow = cfg;
                break;
            }
        }

        // 如果没找到当前窗口，找第一个未开始的窗口作为 nextWindow
        if (currentWindow == null) {
            for (AttendanceTimeConfig cfg : configs) {
                LocalTime start = LocalTime.parse(cfg.getStartTime());
                if (now.isBefore(start)) {
                    nextWindow = cfg;
                    break;
                }
            }
        }

        Map<String, Object> result = new HashMap<>();

        // 当前窗口信息
        if (currentWindow != null) {
            result.put("currentWindow", windowToMap(currentWindow));

            // 查今天该时段是否已打卡
            AttendanceRecord record = attendanceRecordMapper.selectOne(
                    new QueryWrapper<AttendanceRecord>()
                            .eq("employee_id", employeeId)
                            .eq("check_in_date", today)
                            .eq("time_config_id", currentWindow.getId()));

            if (record != null) {
                result.put("checkedIn", true);
                Map<String, Object> recMap = new HashMap<>();
                recMap.put("checkInTime", record.getCheckInTime());
                recMap.put("label", currentWindow.getLabel());
                result.put("record", recMap);
            } else {
                result.put("checkedIn", false);
                result.put("record", null);
            }
        } else {
            result.put("currentWindow", null);
            result.put("checkedIn", false);
            result.put("record", null);
        }

        // 下一窗口
        if (nextWindow != null) {
            result.put("nextWindow", windowToMap(nextWindow));
        } else {
            result.put("nextWindow", null);
        }

        // 最近一次打卡（窗口间显示用）
        AttendanceRecord lastRecord = attendanceRecordMapper.selectOne(
                new QueryWrapper<AttendanceRecord>()
                        .eq("employee_id", employeeId)
                        .eq("check_in_date", today)
                        .orderByDesc("created_at")
                        .last("LIMIT 1"));

        if (lastRecord != null && (currentWindow == null || !Objects.equals(lastRecord.getTimeConfigId(), currentWindow.getId()))) {
            Map<String, Object> lastMap = new HashMap<>();
            lastMap.put("checkInTime", lastRecord.getCheckInTime());
            // 查 label（旧记录 timeConfigId 可能为 null）
            String label = "";
            if (lastRecord.getTimeConfigId() != null) {
                AttendanceTimeConfig cfg = timeConfigMapper.selectById(lastRecord.getTimeConfigId());
                if (cfg != null) label = cfg.getLabel();
            }
            lastMap.put("label", label);
            result.put("lastRecord", lastMap);
        } else {
            result.put("lastRecord", null);
        }

        return result;
    }

    @Override
    public IPage<Map<String, Object>> records(int scope, String employeeId, String deptId,
                                              String checkInType, String yearMonth, int page, int pageSize) {
        QueryWrapper<AttendanceRecord> qw = new QueryWrapper<>();
        qw.likeRight("check_in_date", yearMonth);

        // scope 控制数据范围
        Set<String> allowedEmployeeIds = resolveEmployeeIdsByScope(scope, employeeId, deptId);
        if (allowedEmployeeIds != null) {
            if (allowedEmployeeIds.isEmpty()) {
                return new Page<>(page, pageSize, 0);
            }
            qw.in("employee_id", allowedEmployeeIds);
        }

        // 类型筛选（交集）
        if (checkInType != null && !checkInType.isBlank()) {
            qw.eq("check_in_type", checkInType);
        }

        qw.orderByDesc("check_in_date");
        IPage<AttendanceRecord> result = attendanceRecordMapper.selectPage(new Page<>(page, pageSize), qw);
        List<AttendanceRecord> records = result.getRecords();

        // 填充时间段标签
        for (AttendanceRecord rec : records) {
            if (rec.getTimeConfigId() != null) {
                AttendanceTimeConfig cfg = timeConfigMapper.selectById(rec.getTimeConfigId());
                if (cfg != null) rec.setTimeConfigLabel(cfg.getLabel());
            }
        }

        // 批量查员工姓名
        Map<String, String> nameMap = batchFetchEmployeeNames(
                records.stream().map(AttendanceRecord::getEmployeeId).collect(Collectors.toSet()));

        // 转换为 Map 列表
        List<Map<String, Object>> mapList = records.stream().map(rec -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", rec.getId());
            m.put("employeeId", rec.getEmployeeId());
            m.put("employeeName", nameMap.getOrDefault(rec.getEmployeeId(), ""));
            m.put("timeConfigId", rec.getTimeConfigId());
            m.put("timeConfigLabel", rec.getTimeConfigLabel());
            m.put("checkInDate", rec.getCheckInDate());
            m.put("checkInTime", rec.getCheckInTime());
            m.put("checkInType", rec.getCheckInType());
            m.put("checkInIp", rec.getCheckInIp());
            m.put("checkInLocation", rec.getCheckInLocation());
            m.put("remark", rec.getRemark());
            m.put("createdAt", rec.getCreatedAt());
            return m;
        }).collect(Collectors.toList());

        // 构造分页结果
        IPage<Map<String, Object>> mapPage = new Page<>(page, pageSize, result.getTotal());
        mapPage.setRecords(mapList);
        return mapPage;
    }

    /**
     * 根据 scope 确定可见的员工 ID 集合。
     * scope=1 → 仅自身
     * scope=2 → 当前员工所在部门及子部门的所有员工
     * scope=3 → 全公司（返回 null 表示不加限制）；若指定 deptId 则只查该部门及子部门
     */
    private Set<String> resolveEmployeeIdsByScope(int scope, String employeeId, String deptId) {
        try {
            if (scope == 1) {
                return Set.of(employeeId);
            }

            if (scope == 2) {
                // 查当前员工所在部门
                Result<EmployeeInternalDTO> empR = employeeFeignClient.getById(employeeId);
                if (empR == null || empR.getData() == null || empR.getData().getDepartmentId() == null) {
                    log.warn("查员工部门失败或无部门: employeeId={}", employeeId);
                    return Set.of(employeeId); // 兜底：只看自己
                }
                String myDeptId = empR.getData().getDepartmentId();
                return resolveDeptEmployeeIds(myDeptId);
            }

            if (scope == 3) {
                if (deptId != null && !deptId.isBlank()) {
                    return resolveDeptEmployeeIds(deptId);
                }
                return null; // 全公司，不加限制
            }

            return Set.of(employeeId); // 未知 scope，兜底
        } catch (Exception e) {
            log.warn("解析员工范围失败, fallback 到仅个人: {}", e.getMessage());
            return Set.of(employeeId);
        }
    }

    /**
     * 获取指定部门及所有子部门的员工 ID 集合。
     */
    private Set<String> resolveDeptEmployeeIds(String deptId) {
        try {
            Result<List<String>> subDeptR = departmentFeignClient.getSubDeptIds(deptId);
            List<String> deptIds = new ArrayList<>();
            deptIds.add(deptId); // 含自身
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

    /**
     * 批量查员工姓名。
     */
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

    private Map<String, Object> windowToMap(AttendanceTimeConfig cfg) {
        Map<String, Object> m = new HashMap<>();
        m.put("id", cfg.getId());
        m.put("label", cfg.getLabel());
        m.put("type", cfg.getType());
        m.put("startTime", cfg.getStartTime());
        m.put("endTime", cfg.getEndTime());
        return m;
    }
}
