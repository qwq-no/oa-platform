package com.example.oa.business.support;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 补卡候选（可补卡清单）的纯计算部分（B90）。
 * <p>
 * 为什么不复用 {@code gapDates}：那边是**整天无记录**语义（扫描提醒用），
 * 而补卡是按**卡类型**补的——只打了上班卡、缺下班卡的人也要能补。
 * 这里以「工作日 × 卡类型」为粒度，每天最多两条。
 * <p>
 * 口径（与 {@code apply()} 保持一致）：
 * <ul>
 *   <li>工作日 = 周一至周五、且不晚于今天，唯一出处 {@link AttendanceWorkday}；</li>
 *   <li>缺卡 = 该日该卡类型没有对应 {@code attendance_record}（按 time_config_id 区分类型）；</li>
 *   <li>整天被生效请假覆盖 → 当天两种卡都不出现；</li>
 *   <li>已申请过补卡（任何状态）→ 该日该类型不再出现，因为 {@code apply()} 会直接拒绝；</li>
 *   <li>排序：日期降序，同日上班卡在前。</li>
 * </ul>
 * 纯函数、不碰库、不读系统时钟：today 由调用方传入，方便单测与固定演示日期。
 */
public final class AttendanceMakeupCandidates {

    public static final String CHECK_IN = "check_in";
    public static final String CHECK_OUT = "check_out";
    public static final int DEFAULT_DAYS = 30;
    public static final int MAX_DAYS = 90;

    private AttendanceMakeupCandidates() {
    }

    /** 某卡类型当前生效的时段配置（每个类型只取 sort_order 最小的一条）。 */
    public record Card(String timeConfigId, String label, String startTime, String endTime) {
    }

    /** 一条候选：哪天的哪种卡。 */
    public record Slot(LocalDate checkDate, String checkType, String label, String timeConfigLabel) {
    }

    /** days 归一：空 → 30；小于 1 → 1；超过 90 → 90。 */
    public static int normalizeDays(Integer days) {
        if (days == null) {
            return DEFAULT_DAYS;
        }
        if (days < 1) {
            return 1;
        }
        return Math.min(days, MAX_DAYS);
    }

    /** 窗口起点（含）：today 往前共 days 天。与 {@link #build} 共用，避免两处各算一遍。 */
    public static LocalDate windowStart(LocalDate today, int days) {
        return today.minusDays(days - 1L);
    }

    /** 补卡记录的识别键：日期 + 时段配置（记录表用 time_config_id 区分卡类型）。 */
    public static String recordKey(LocalDate date, String timeConfigId) {
        return date + "|" + timeConfigId;
    }

    /** 已申请补卡的识别键：日期 + 卡类型（与 attendance_makeup 唯一键同粒度）。 */
    public static String applyKey(LocalDate date, String checkType) {
        return date + "|" + checkType;
    }

    public static String weekdayLabel(LocalDate date) {
        DayOfWeek dow = date.getDayOfWeek();
        return switch (dow) {
            case MONDAY -> "周一";
            case TUESDAY -> "周二";
            case WEDNESDAY -> "周三";
            case THURSDAY -> "周四";
            case FRIDAY -> "周五";
            case SATURDAY -> "周六";
            case SUNDAY -> "周日";
        };
    }

    public static String cardLabel(String checkType) {
        return CHECK_OUT.equals(checkType) ? "下班卡" : "上班卡";
    }

    /** 展示用配置名：上午签到(07:00-09:30)。 */
    static String configLabel(Card card) {
        return card.label() + "(" + hhmm(card.startTime()) + "-" + hhmm(card.endTime()) + ")";
    }

    private static String hhmm(String time) {
        String text = time == null ? "" : time;
        return text.length() > 5 ? text.substring(0, 5) : text;
    }

    /**
     * 算出可补卡清单。
     *
     * @param today        参照日（含当天）
     * @param days         窗口天数，调用方需先过 {@link #normalizeDays}
     * @param cardByType   卡类型 → 生效配置；缺某个类型则该类型不出候选
     * @param recordedKeys {@link #recordKey} 集合，已有打卡的「日期+配置」
     * @param leaveDates   整天被生效请假覆盖的日期
     * @param appliedKeys  {@link #applyKey} 集合，已申请过补卡的「日期+类型」
     */
    public static List<Slot> build(LocalDate today,
                                   int days,
                                   Map<String, Card> cardByType,
                                   Set<String> recordedKeys,
                                   Set<LocalDate> leaveDates,
                                   Set<String> appliedKeys) {
        Set<LocalDate> workDates = AttendanceWorkday.datesBetween(windowStart(today, days), today);
        List<Slot> slots = new ArrayList<>();
        for (LocalDate date : workDates) {
            if (leaveDates.contains(date)) {
                continue;
            }
            for (String checkType : List.of(CHECK_IN, CHECK_OUT)) {
                Card card = cardByType.get(checkType);
                if (card == null) {
                    continue;
                }
                if (recordedKeys.contains(recordKey(date, card.timeConfigId()))) {
                    continue;
                }
                if (appliedKeys.contains(applyKey(date, checkType))) {
                    continue;
                }
                slots.add(new Slot(date, checkType, cardLabel(checkType), configLabel(card)));
            }
        }
        // 日期降序；同日 "check_in" < "check_out" 自然把上班卡排前面
        slots.sort(Comparator.comparing(Slot::checkDate).reversed().thenComparing(Slot::checkType));
        return slots;
    }
}
