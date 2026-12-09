package com.example.oa.business.support;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Set;
import java.util.TreeSet;

/**
 * 考勤"工作日"口径的唯一出处（B62）。
 * <p>
 * 现状：周一至周五算工作日，未接节假日表（与 {@code AttendanceServiceImpl.monthly} 既有算法一致）。
 * 月度统计、缺卡扫描共用这里，避免两套口径——B61 之前 monthly 里是内联循环，B62 抽出来复用。
 */
public final class AttendanceWorkday {

    private AttendanceWorkday() {
    }

    public static boolean isWorkday(LocalDate date) {
        DayOfWeek dow = date.getDayOfWeek();
        return dow != DayOfWeek.SATURDAY && dow != DayOfWeek.SUNDAY;
    }

    /** 区间（含两端）内的工作日，升序。 */
    public static Set<LocalDate> datesBetween(LocalDate fromInclusive, LocalDate toInclusive) {
        Set<LocalDate> dates = new TreeSet<>();
        for (LocalDate d = fromInclusive; !d.isAfter(toInclusive); d = d.plusDays(1)) {
            if (isWorkday(d)) {
                dates.add(d);
            }
        }
        return dates;
    }

    /**
     * 某月"应上班日"：整月的工作日；当月只算到今天（未来月份为空）。与 monthly 口径一致。
     */
    public static Set<LocalDate> workDatesOfMonth(YearMonth month, LocalDate today) {
        LocalDate first = month.atDay(1);
        if (first.isAfter(today)) {
            return new TreeSet<>();
        }
        LocalDate end = month.equals(YearMonth.from(today)) ? today : month.atEndOfMonth();
        return datesBetween(first, end);
    }
}
