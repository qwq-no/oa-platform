package com.example.oa.business.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.example.oa.business.mapper.AttendanceRecordMapper;
import com.example.oa.business.pojo.entity.AttendanceRecord;
import com.example.oa.business.support.AttendanceRateCalculator;
import com.example.oa.business.support.AttendanceWorkday;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * B126：AI 助手的考勤统计（只做出勤率与迟到次数，不让模型计算数字）。
 * <p>
 * 出勤率逐工作日复用 {@link AttendanceRateCalculator} 后按人次汇总：
 * Σ达标 / Σ应出勤 * 100；dateTo 超过今天时截到今天。迟到次数只数
 * {@code check_in_type='late'} 且落在日期区间、可见员工范围内（null=全公司不加员工过滤）的行。
 */
@Service
@RequiredArgsConstructor
public class AssistantAttendanceStatsService {

    public static final String METRIC_ATTENDANCE_RATE = "attendance_rate";
    public static final String METRIC_LATE_COUNT = "late_count";
    static final int MAX_ATTENDANCE_RATE_DAYS = 62;
    static final int MAX_LATE_COUNT_DAYS = 366;

    private final AttendanceRateCalculator attendanceRateCalculator;
    private final AttendanceRecordMapper attendanceRecordMapper;

    /**
     * @param allowedIds null 表示全公司不加员工过滤（仅迟到次数使用）；空集合表示范围内没有员工
     * @return 参数/区间不合法时 empty（调用方不查数）；否则是统计结果与规范化日期
     */
    public Optional<StatsResult> calculate(String metric, String dateFrom, String dateTo,
                                           Set<String> allowedIds) {
        if (metric == null || dateFrom == null || dateTo == null) {
            return Optional.empty();
        }
        LocalDate from;
        LocalDate to;
        try {
            from = LocalDate.parse(dateFrom.trim());
            to = LocalDate.parse(dateTo.trim());
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
        if (from.isAfter(to)) {
            return Optional.empty();
        }
        long calendarDays = ChronoUnit.DAYS.between(from, to) + 1;

        if (METRIC_ATTENDANCE_RATE.equals(metric)) {
            if (allowedIds == null || calendarDays > MAX_ATTENDANCE_RATE_DAYS) {
                return Optional.empty();
            }
            LocalDate today = LocalDate.now();
            LocalDate effectiveTo = to.isAfter(today) ? today : to;
            Set<LocalDate> workdays = AttendanceWorkday.datesBetween(from, effectiveTo);
            if (allowedIds.isEmpty()) {
                return Optional.of(new StatsResult(metric, from.toString(), effectiveTo.toString(),
                        workdays.size(), 0, 0, 0, 0, 0));
            }
            List<String> employeeIds = new ArrayList<>(allowedIds);
            int total = 0;
            int attended = 0;
            int onLeave = 0;
            for (LocalDate date : workdays) {
                Map<String, Object> day = attendanceRateCalculator.daily(date.toString(), employeeIds);
                total += number(day.get("total"));
                attended += number(day.get("attended"));
                onLeave += number(day.get("onLeave"));
            }
            int rate = total > 0 ? (int) (((double) attended / total) * 100) : 0;
            return Optional.of(new StatsResult(metric, from.toString(), effectiveTo.toString(),
                    workdays.size(), total, attended, onLeave, rate, 0));
        }

        if (METRIC_LATE_COUNT.equals(metric)) {
            if (calendarDays > MAX_LATE_COUNT_DAYS) {
                return Optional.empty();
            }
            long count = 0;
            if (allowedIds == null || !allowedIds.isEmpty()) {
                QueryWrapper<AttendanceRecord> query = new QueryWrapper<AttendanceRecord>()
                        .eq("check_in_type", "late")
                        .ge("check_in_date", from.toString())
                        .le("check_in_date", to.toString());
                if (allowedIds != null) {
                    query.in("employee_id", allowedIds);
                }
                Long selected = attendanceRecordMapper.selectCount(query);
                count = selected == null ? 0 : selected;
            }
            return Optional.of(new StatsResult(metric, from.toString(), to.toString(),
                    0, 0, 0, 0, 0, count));
        }

        return Optional.empty();
    }

    private static int number(Object value) {
        return value instanceof Number number ? number.intValue() : 0;
    }

    public record StatsResult(String metric, String dateFrom, String dateTo, int workdays,
                              int total, int attended, int onLeave, int rate, long lateCount) {

        public String answerTail() {
            if (METRIC_LATE_COUNT.equals(metric)) {
                return dateFrom + " 至 " + dateTo + " 共迟到 " + lateCount + " 次。";
            }
            if (total == 0) {
                return dateFrom + " 至 " + dateTo + "（" + workdays
                        + " 个工作日）没有可统计的应出勤人员（区间内无工作日或应出勤人员均在请假）。";
            }
            return dateFrom + " 至 " + dateTo + "（" + workdays + " 个工作日）出勤率为 " + rate
                    + "%：应出勤 " + total + " 人次，达标 " + attended + " 人次，请假 " + onLeave + " 人次。";
        }
    }
}
