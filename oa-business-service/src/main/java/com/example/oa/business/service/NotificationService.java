package com.example.oa.business.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.example.oa.business.pojo.dto.NotificationPublishDTO;
import com.example.oa.business.pojo.entity.Notification;

import java.util.Map;

public interface NotificationService {
    /**
     * 发布通知/公告。
     *
     * @return 新建的 {@code notification.id}（B72 起返回，供 Agent 账本记录与「未读才可撤回」的补偿）
     */
    String publish(String publisherId, NotificationPublishDTO dto);
    IPage<Notification> list(String userId, int page, int pageSize);
    long unreadCount(String userId);
    Map<String, Long> unreadCountByType(String userId);
    void markRead(String notificationId, String userId);
    void markAllRead(String userId);
}
