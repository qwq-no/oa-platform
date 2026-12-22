package com.example.oa.business.support;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.example.oa.business.mapper.AttendanceRecordMapper;
import com.example.oa.business.mapper.AttendanceTimeConfigMapper;
import com.example.oa.business.mapper.LeaveRequestMapper;
import com.example.oa.business.pojo.entity.AttendanceRecord;
import com.example.oa.business.pojo.entity.AttendanceTimeConfig;
import com.example.oa.business.pojo.entity.LeaveRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * B126：出勤率单日算法（从看板抽出，看板与助手统计共用同一口径）。
 * <p>
 * 应出勤 = 范围内员工 − 当日已批请假；达标 = 当日所有启用考勤时段均有打卡记录；
 * rate = attended / total * 100（取整）。分母为 0 时仍返回 0，仅表示未计算；展示层不得当 0% 使用。
 */
@Component
@RequiredArgsConstructor
public class AttendanceRateCalculator {

    private final AttendanceRecordMapper attendanceRecordMapper;
    private final LeaveRequestMapper leaveRequestMapper;
    private final AttendanceTimeConfigMapper timeConfigMapper;

    public Map<String, Object> daily(String date, List<String> deptEmployeeIds) {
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

    public Set<String> getOnLeaveEmployeeIds(String date, List<String> deptEmployeeIds) {
        if (deptEmployeeIds.isEmpty()) return Set.of();
        List<LeaveRequest> leaves = leaveRequestMapper.selectList(
                new QueryWrapper<LeaveRequest>()
                        .in("employee_id", deptEmployeeIds)
                        .eq("status", "approved")
                        .le("start_date", date)
                        .ge("end_date", date));
        return leaves.stream().map(LeaveRequest::getEmployeeId).collect(Collectors.toSet());
    }
}
