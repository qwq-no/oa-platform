package com.example.oa.business.task;

import com.example.oa.business.pojo.dto.AttendanceMakeupScanDTO;
import com.example.oa.business.service.AttendanceMakeupService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** B65 定时补卡月扫：扫上月、发布人取 admin、异常自己吞。 */
class AttendanceMakeupScanTaskTest {

    private AttendanceMakeupService makeupService;
    private AdminPublisher adminPublisher;
    private AttendanceMakeupScanTask task;

    @BeforeEach
    void setUp() {
        makeupService = mock(AttendanceMakeupService.class);
        adminPublisher = mock(AdminPublisher.class);
        task = new AttendanceMakeupScanTask(makeupService, adminPublisher);
    }

    @Test
    void 扫上一个月() {
        when(adminPublisher.resolve()).thenReturn("u1");
        when(makeupService.scan(any(), eq("u1"))).thenReturn(body("2026-11", 2));

        task.scanLastMonth();

        ArgumentCaptor<AttendanceMakeupScanDTO> captor = ArgumentCaptor.forClass(AttendanceMakeupScanDTO.class);
        verify(makeupService).scan(captor.capture(), eq("u1"));
        assertEquals(YearMonth.now().minusMonths(1).toString(), captor.getValue().getMonth());
        assertEquals(null, captor.getValue().getEmployeeIds());
    }

    @Test
    void 无管理员账号时跳过() {
        when(adminPublisher.resolve()).thenReturn(null);

        task.scanLastMonth();

        verify(makeupService, never()).scan(any(), anyString());
    }

    @Test
    void 重复触发第二次零提醒也不抛异常() {
        when(adminPublisher.resolve()).thenReturn("u1");
        when(makeupService.scan(any(), eq("u1"))).thenReturn(body("2026-11", 2)).thenReturn(body("2026-11", 0));

        task.scanLastMonth();
        assertDoesNotThrow(() -> task.scanLastMonth());

        verify(makeupService, org.mockito.Mockito.times(2)).scan(any(), eq("u1"));
    }

    @Test
    void 扫描抛异常不冒到调度线程() {
        when(adminPublisher.resolve()).thenReturn("u1");
        when(makeupService.scan(any(), eq("u1"))).thenThrow(new RuntimeException("库挂了"));

        assertDoesNotThrow(() -> task.scanLastMonth());
    }

    private static Map<String, Object> body(String month, int reminders) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("month", month);
        m.put("scanned", 3);
        m.put("withGap", reminders);
        m.put("reminders", reminders);
        m.put("totalGapDays", reminders * 2);
        return m;
    }
}
