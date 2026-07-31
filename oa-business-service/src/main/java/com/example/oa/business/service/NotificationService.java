package com.example.oa.business.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.example.oa.business.pojo.dto.NotificationPublishDTO;
import com.example.oa.business.pojo.entity.Notification;

import java.util.Map;

public interface NotificationService {
    void publish(String publisherId, NotificationPublishDTO dto);
    IPage<Notification> list(String userId, int page, int pageSize);
    long unreadCount(String userId);
    Map<String, Long> unreadCountByType(String userId);
    void markRead(String notificationId, String userId);
    void markAllRead(String userId);
}
