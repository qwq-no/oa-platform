package com.example.oa.business.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.example.oa.business.feign.DepartmentFeignClient;
import com.example.oa.business.feign.EmployeeFeignClient;
import com.example.oa.business.mapper.NotificationMapper;
import com.example.oa.business.mapper.NotificationUserMapper;
import com.example.oa.business.pojo.entity.NotificationUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * B65：未读口径。公告（target_type='all'）只算一次——定向回执里的 is_read=0 行
 * 若同时命中「没有已读回执的公告」，会被计两遍（demo 数据曾把 3 算成 8）。
 */
class NotificationServiceImplTest {

    private NotificationMapper notificationMapper;
    private NotificationUserMapper notificationUserMapper;
    private NotificationServiceImpl service;

    @BeforeEach
    void setUp() {
        notificationMapper = mock(NotificationMapper.class);
        notificationUserMapper = mock(NotificationUserMapper.class);
        service = new NotificationServiceImpl(notificationMapper, notificationUserMapper,
                mock(EmployeeFeignClient.class), mock(DepartmentFeignClient.class));
    }

    @Test
    void unreadCount_公告不计入定向未读() {
        when(notificationUserMapper.selectCount(any())).thenReturn(0L);
        when(notificationMapper.selectCount(any())).thenReturn(3L);

        assertEquals(3L, service.unreadCount("u1"));

        ArgumentCaptor<QueryWrapper<NotificationUser>> captor = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(notificationUserMapper).selectCount(captor.capture());
        String sql = captor.getValue().getCustomSqlSegment();
        assertTrue(sql.contains("SELECT id FROM notification WHERE target_type = 'all'"),
                "定向未读必须用子查询排除公告，实际：" + sql);
    }

    @Test
    void unreadCountByType_定向与公告分开计() {
        when(notificationUserMapper.selectCount(any())).thenReturn(2L);
        when(notificationMapper.selectCount(any())).thenReturn(3L);

        Map<String, Long> r = service.unreadCountByType("u1");

        assertEquals(5L, r.get("total"));
        assertEquals(2L, r.get("notice"));
        assertEquals(3L, r.get("announcement"));
    }
}

