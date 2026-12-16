package com.example.oa.business.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.example.oa.business.feign.DepartmentFeignClient;
import com.example.oa.business.feign.EmployeeFeignClient;
import com.example.oa.business.mapper.NotificationMapper;
import com.example.oa.business.mapper.NotificationUserMapper;
import com.example.oa.business.pojo.dto.NotificationPublishDTO;
import com.example.oa.business.pojo.entity.Notification;
import com.example.oa.business.pojo.entity.NotificationUser;
import com.example.oa.common.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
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
    void publish_passes_biz_fields_to_entity() {
        NotificationPublishDTO dto = new NotificationPublishDTO();
        dto.setTitle("请假待审批");
        dto.setType("notice");
        dto.setBizType("leave_approval");
        dto.setBizId("L1");
        when(notificationMapper.insert(any(Notification.class))).thenReturn(1);

        service.publish("E1", dto);

        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationMapper).insert(captor.capture());
        assertEquals("leave_approval", captor.getValue().getBizType());
        assertEquals("L1", captor.getValue().getBizId());
    }

    @Test
    void publish_blank_biz_fields_stored_as_null() {
        NotificationPublishDTO dto = new NotificationPublishDTO();
        dto.setTitle("普通通知");
        dto.setType("notice");
        dto.setBizType("  ");
        dto.setBizId("");
        when(notificationMapper.insert(any(Notification.class))).thenReturn(1);

        service.publish("E1", dto);

        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationMapper).insert(captor.capture());
        assertNull(captor.getValue().getBizType());
        assertNull(captor.getValue().getBizId());
    }

    @Test
    void markReadByBiz_binds_biz_params_and_marks_read_at() {
        when(notificationUserMapper.update(isNull(), any())).thenReturn(2);

        int rows = service.markReadByBiz("leave_approval", "L1");

        assertEquals(2, rows);
        ArgumentCaptor<UpdateWrapper<NotificationUser>> captor =
                ArgumentCaptor.forClass(UpdateWrapper.class);
        verify(notificationUserMapper).update(isNull(), captor.capture());
        UpdateWrapper<NotificationUser> wrapper = captor.getValue();
        String sql = wrapper.getCustomSqlSegment();
        assertTrue(sql.contains("biz_type = #{"), "biz_type 必须走参数绑定: " + sql);
        assertTrue(sql.contains("biz_id = #{"), "biz_id 必须走参数绑定: " + sql);
        assertTrue(sql.contains("is_read = #{"), sql);
        assertFalse(sql.contains("'leave_approval'"), "bizType 不能拼进 SQL: " + sql);
        assertFalse(sql.contains("'L1'"), "bizId 不能拼进 SQL: " + sql);
        assertTrue(wrapper.getParamNameValuePairs().containsValue("leave_approval"),
                "参数表应含 bizType 原值");
        assertTrue(wrapper.getParamNameValuePairs().containsValue("L1"),
                "参数表应含 bizId 原值");
        assertTrue(wrapper.getSqlSet().contains("read_at"), wrapper.getSqlSet());
    }

    @Test
    void markReadByBiz_blank_biz_returns_zero_without_update() {
        assertEquals(0, service.markReadByBiz(" ", "L1"));
        assertEquals(0, service.markReadByBiz("leave_approval", null));
        verify(notificationUserMapper, never()).update(any(), any());
    }

    @Test
    void list_notice_filters_type_keeps_visibility_and_pins_announcements() {
        when(notificationMapper.selectPage(any(), any())).thenAnswer(inv -> inv.getArgument(0));

        service.list("u5", "notice", 1, 10);

        ArgumentCaptor<QueryWrapper<Notification>> captor = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(notificationMapper).selectPage(any(), captor.capture());
        QueryWrapper<Notification> qw = captor.getValue();
        String sql = qw.getSqlSegment();
        assertTrue(sql.contains("status ="), sql);
        assertTrue(sql.contains("target_type ="), "可见性条件不能丢: " + sql);
        assertTrue(sql.contains("EXISTS (SELECT 1 FROM notification_user"), "可见性子查询不能丢: " + sql);
        assertTrue(sql.contains("type = #{"), "类型筛选必须走参数绑定: " + sql);
        assertTrue(qw.getParamNameValuePairs().containsValue("notice"), "筛选值应进入参数表");
        assertTrue(sql.contains("ORDER BY"), sql);
        assertTrue(sql.contains("type = 'announcement' DESC"), "公告必须置顶: " + sql);
        assertTrue(sql.contains("publish_time DESC"), "其余按发布时间倒序: " + sql);
    }

    @Test
    void list_reminder_is_case_insensitive_and_excludes_notice_announcement() {
        when(notificationMapper.selectPage(any(), any())).thenAnswer(inv -> inv.getArgument(0));

        service.list("u5", "  Reminder ", 1, 10);

        ArgumentCaptor<QueryWrapper<Notification>> captor = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(notificationMapper).selectPage(any(), captor.capture());
        QueryWrapper<Notification> qw = captor.getValue();
        String sql = qw.getSqlSegment();
        assertTrue(sql.contains("type NOT IN"), "reminder 必须排除 notice/announcement: " + sql);
        assertTrue(qw.getParamNameValuePairs().containsValue("notice"));
        assertTrue(qw.getParamNameValuePairs().containsValue("announcement"));
        assertTrue(sql.contains("type = 'announcement' DESC"), sql);
        assertTrue(sql.contains("publish_time DESC"), sql);
    }

    @Test
    void list_all_blank_or_null_does_not_filter_by_type() {
        when(notificationMapper.selectPage(any(), any())).thenAnswer(inv -> inv.getArgument(0));

        service.list("u5", "all", 1, 10);
        service.list("u5", "   ", 1, 10);
        service.list("u5", null, 1, 10);

        ArgumentCaptor<QueryWrapper<Notification>> captor = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(notificationMapper, times(3)).selectPage(any(), captor.capture());
        for (QueryWrapper<Notification> qw : captor.getAllValues()) {
            String sql = qw.getSqlSegment();
            assertFalse(sql.contains("type NOT IN"), "all/空白不应加排除条件: " + sql);
            assertFalse(qw.getParamNameValuePairs().containsValue("notice"), "全部时不应有 notice 筛选参数");
            assertFalse(qw.getParamNameValuePairs().containsValue("announcement"), "全部时不应有 announcement 筛选参数");
            assertFalse(qw.getParamNameValuePairs().containsValue("reminder"), "全部时不应有 reminder 筛选参数");
            assertTrue(sql.contains("type = 'announcement' DESC"), "全部时公告仍置顶: " + sql);
        }
    }

    @Test
    void list_unsupported_type_throws_business_exception_without_query() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.list("u5", "foo", 1, 10));

        assertEquals("不支持的通知分类", e.getMsg());
        verify(notificationMapper, never()).selectPage(any(), any());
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

