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

    /**
     * 通知分页列表（B111）。
     *
     * @param type 分类筛选：{@code null}/空白/{@code all}=全部；{@code notice}/{@code announcement}
     *             按类型精确筛；{@code reminder}=所有非 notice/非 announcement 的提醒；其它值抛业务异常
     */
    IPage<Notification> list(String userId, String type, int page, int pageSize);
    long unreadCount(String userId);
    Map<String, Long> unreadCountByType(String userId);
    void markRead(String notificationId, String userId);
    void markAllRead(String userId);

    /**
     * 按业务单把所有收件人的未读通知置为已读（B109）。
     * <p>只匹配 {@code notification.biz_type/biz_id} 对应的 {@code notification_user}，
     * 不按 userId 过滤；调用方必须保证「本单下一步要发的通知」尚未发布。
     *
     * @return 实际更新的未读行数
     */
    int markReadByBiz(String bizType, String bizId);
}
