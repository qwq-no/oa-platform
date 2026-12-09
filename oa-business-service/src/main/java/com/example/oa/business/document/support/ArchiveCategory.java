package com.example.oa.business.document.support;

import java.time.LocalDate;
import java.util.Locale;

/**
 * 归档口径（B63）：类别映射、保管年限、档案号格式、到期日。全部是纯函数，便于单测。
 * <p>
 * 类别来自 {@code doc_template.doc_type}。当前库里只有 {@code BL}（提单）与 {@code CONTRACT}（合同），
 * 两者都是单证 → {@code DJ}；{@code GW}（公文）留给后续 doc_type 显式声明，
 * 未知值一律归 {@code DJ}（任务书 §二：未知归 DJ，不许猜）。
 */
public final class ArchiveCategory {

    public static final String GW = "GW";
    public static final String DJ = "DJ";

    /** 公文保管 30 年、单证 10 年；0 表示永久（due_date 为 NULL）。 */
    public static final int GW_RETENTION_YEARS = 30;
    public static final int DJ_RETENTION_YEARS = 10;

    private ArchiveCategory() {
    }

    /** doc_type → 类别码。显式公文值才判 GW，其余（含 null/未知）都是 DJ。 */
    public static String of(String docType) {
        if (docType == null) {
            return DJ;
        }
        String t = docType.trim().toUpperCase(Locale.ROOT);
        if (GW.equals(t) || t.startsWith("GW_") || t.equals("GONGWEN") || t.contains("公文")) {
            return GW;
        }
        return DJ;
    }

    public static int retentionYears(String category) {
        return GW.equals(category) ? GW_RETENTION_YEARS : DJ_RETENTION_YEARS;
    }

    /** 到期日：永久（年限 <= 0）返回 null。 */
    public static LocalDate dueDate(LocalDate baseDate, int retentionYears) {
        if (baseDate == null || retentionYears <= 0) {
            return null;
        }
        return baseDate.plusYears(retentionYears);
    }

    /** 档案号：{类别}-{YYYY}-{6 位序号}，如 GW-2026-000123。 */
    public static String archiveNo(String category, int year, int no) {
        return String.format("%s-%04d-%06d", category, year, no);
    }
}
