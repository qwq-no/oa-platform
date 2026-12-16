package com.example.oa.business.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.oa.business.pojo.entity.Notification;
import com.example.oa.business.service.NotificationService;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** B111：通知列表分类参数必须原样交给 service（判断与筛选在 service 内做）。 */
class NotificationControllerTest {

    private NotificationService notificationService;
    private NotificationController controller;
    private HttpServletRequest request;

    @BeforeEach
    void setUp() {
        notificationService = mock(NotificationService.class);
        controller = new NotificationController(notificationService);
        request = mock(HttpServletRequest.class);
        when(request.getHeader("X-User-Id")).thenReturn("u5");
    }

    @Test
    void list_passes_type_to_service() {
        when(notificationService.list("u5", "reminder", 2, 20)).thenReturn(new Page<Notification>());

        controller.list(request, 2, 20, "reminder");

        verify(notificationService).list("u5", "reminder", 2, 20);
    }

    @Test
    void list_without_type_passes_null() {
        when(notificationService.list(eq("u5"), isNull(), eq(1), eq(10))).thenReturn(new Page<Notification>());

        controller.list(request, 1, 10, null);

        verify(notificationService).list("u5", null, 1, 10);
    }
}
