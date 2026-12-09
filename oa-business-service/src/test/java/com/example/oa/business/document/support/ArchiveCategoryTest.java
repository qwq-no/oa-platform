package com.example.oa.business.document.support;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** B63 归档口径：类别映射、保管年限、档案号格式、到期日。 */
class ArchiveCategoryTest {

    @Test
    void 现有doc_type都归单证() {
        assertEquals(ArchiveCategory.DJ, ArchiveCategory.of("CONTRACT"));
        assertEquals(ArchiveCategory.DJ, ArchiveCategory.of("BL"));
        assertEquals(ArchiveCategory.DJ, ArchiveCategory.of("contract"));
        assertEquals(ArchiveCategory.DJ, ArchiveCategory.of(null));
        assertEquals(ArchiveCategory.DJ, ArchiveCategory.of("UNKNOWN_TYPE"));
    }

    @Test
    void 显式公文值才归GW() {
        assertEquals(ArchiveCategory.GW, ArchiveCategory.of("GW"));
        assertEquals(ArchiveCategory.GW, ArchiveCategory.of("gw_report"));
        assertEquals(ArchiveCategory.GW, ArchiveCategory.of("公文"));
        assertEquals(ArchiveCategory.GW, ArchiveCategory.of("GONGWEN"));
    }

    @Test
    void 保管年限按类别() {
        assertEquals(30, ArchiveCategory.retentionYears(ArchiveCategory.GW));
        assertEquals(10, ArchiveCategory.retentionYears(ArchiveCategory.DJ));
    }

    @Test
    void 到期日按年限推算_永久为null() {
        LocalDate base = LocalDate.of(2026, 12, 9);
        assertEquals(LocalDate.of(2036, 12, 9), ArchiveCategory.dueDate(base, 10));
        assertEquals(LocalDate.of(2056, 12, 9), ArchiveCategory.dueDate(base, 30));
        assertNull(ArchiveCategory.dueDate(base, 0));
        assertNull(ArchiveCategory.dueDate(null, 10));
    }

    @Test
    void 档案号六位补零() {
        assertEquals("DJ-2026-000001", ArchiveCategory.archiveNo(ArchiveCategory.DJ, 2026, 1));
        assertEquals("GW-2026-000123", ArchiveCategory.archiveNo(ArchiveCategory.GW, 2026, 123));
    }
}
