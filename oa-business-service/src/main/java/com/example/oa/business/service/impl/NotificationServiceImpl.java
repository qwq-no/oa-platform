package com.example.oa.business.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.oa.business.feign.DepartmentFeignClient;
import com.example.oa.business.feign.EmployeeFeignClient;
import com.example.oa.business.mapper.NotificationMapper;
import com.example.oa.business.mapper.NotificationUserMapper;
import com.example.oa.business.pojo.dto.EmployeeInternalDTO;
import com.example.oa.business.pojo.dto.NotificationPublishDTO;
import com.example.oa.business.pojo.entity.Notification;
import com.example.oa.business.pojo.entity.NotificationUser;
import com.example.oa.business.service.NotificationService;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.result.Result;
import com.example.oa.common.utils.TokenUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
public class NotificationServiceImpl implements NotificationService {

    private static final DateTimeFormatter DB_DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** 公告（全员可见）的 id 子查询：未读口径里公告只算一次，别和定向回执重复计。 */
    private static final String ANNOUNCEMENT_IDS = "SELECT id FROM notification WHERE target_type = 'all'";

    private final NotificationMapper notificationMapper;
    private final NotificationUserMapper notificationUserMapper;
    private final EmployeeFeignClient employeeFeignClient;
    private final DepartmentFeignClient departmentFeignClient;

    public NotificationServiceImpl(NotificationMapper notificationMapper,
                                   NotificationUserMapper notificationUserMapper,
                                   EmployeeFeignClient employeeFeignClient,
                                   DepartmentFeignClient departmentFeignClient) {
        this.notificationMapper = notificationMapper;
        this.notificationUserMapper = notificationUserMapper;
        this.employeeFeignClient = employeeFeignClient;
        this.departmentFeignClient = departmentFeignClient;
    }

    @Override
    @Transactional
    public String publish(String publisherId, NotificationPublishDTO dto) {
        String now = LocalDateTime.now().format(DB_DT);

        // 1. 插入 notification 记录
        Notification n = new Notification();
        n.setId(TokenUtil.newUuid());
        n.setTitle(dto.getTitle());
        n.setContent(dto.getContent());
        n.setType(dto.getType() != null ? dto.getType() : "notice");
        n.setBizType(blankToNull(dto.getBizType()));
        n.setBizId(blankToNull(dto.getBizId()));
        n.setTargetType(dto.getTargetType() != null ? dto.getTargetType() : "all");
        n.setTargetInfo(dto.getTargetInfo());
        n.setPublisherId(publisherId);
        n.setPublishTime(now);
        n.setStatus(1);
        n.setCreatedAt(now);
        n.setUpdatedAt(now);
        notificationMapper.insert(n);

        log.info("发布通知: title={}, type={}, targetType={}, publisherId={}",
                dto.getTitle(), n.getType(), n.getTargetType(), publisherId);

        // 2. 如果是定向推送，预创建 notification_user 记录
        if ("specific".equals(n.getTargetType())) {
            Set<String> targetUserIds = new LinkedHashSet<>();

            // 2a. 按下属选择 — 前端传 userId 列表
            if (dto.getTargetUserIds() != null && !dto.getTargetUserIds().isEmpty()) {
                targetUserIds.addAll(dto.getTargetUserIds());
            }

            // 2b. 按部门选择 — 前端传 departmentIds，Feign 查部门下员工 userId
            if (dto.getTargetDepartmentIds() != null && !dto.getTargetDepartmentIds().isEmpty()) {
                for (String deptId : dto.getTargetDepartmentIds()) {
                    try {
                        Result<List<String>> r = departmentFeignClient.getEmployeeIdsByDept(deptId);
                        if (r != null && r.getData() != null) {
                            targetUserIds.addAll(r.getData());
                        }
                    } catch (Exception e) {
                        log.warn("Feign 查部门员工失败: deptId={}, msg={}", deptId, e.getMessage());
                    }
                }
            }

            // 3. 批量为目标用户创建 notification_user 记录（is_read=0）
            for (String uid : targetUserIds) {
                NotificationUser nu = new NotificationUser();
                nu.setId(TokenUtil.newUuid());
                nu.setNotificationId(n.getId());
                nu.setUserId(uid);
                nu.setIsRead(0);
                nu.setReadAt(null);
                notificationUserMapper.insert(nu);
            }

            log.info("定向通知发布成功: title={}, 目标用户数={}", dto.getTitle(), targetUserIds.size());
        } else {
            log.info("公告发布成功: title={}, 全员可见", dto.getTitle());
        }
        return n.getId();
    }

    @Override
    public IPage<Notification> list(String userId, String type, int page, int pageSize) {
        // 全量公告(target_type='all') 或 定向通知且有 notification_user 记录
        String filter = normalizeType(type);
        Page<Notification> p = new Page<>(page, pageSize);
        QueryWrapper<Notification> qw = new QueryWrapper<Notification>()
                .eq("status", 1)
                .and(w -> w.eq("target_type", "all")
                        .or(sub -> sub.eq("target_type", "specific")
                                .exists("SELECT 1 FROM notification_user nu WHERE nu.notification_id = notification.id AND nu.user_id = '" + userId + "'")));
        if ("reminder".equals(filter)) {
            qw.notIn("type", "notice", "announcement");
        } else if (filter != null) {
            qw.eq("type", filter);
        }
        // 公告置顶，其余按发布时间倒序（type 是列名，表达式写死，不接受外部输入）
        qw.orderByDesc("type = 'announcement'").orderByDesc("publish_time");
        IPage<Notification> result = notificationMapper.selectPage(p, qw);

        List<Notification> records = result.getRecords();
        if (records.isEmpty()) return result;

        // 批量查当前用户的已读状态
        List<String> notificationIds = records.stream()
                .map(Notification::getId).collect(Collectors.toList());
        Set<String> readIds = notificationUserMapper.selectList(
                new QueryWrapper<NotificationUser>()
                        .in("notification_id", notificationIds)
                        .eq("user_id", userId)
                        .eq("is_read", 1))
                .stream()
                .map(NotificationUser::getNotificationId)
                .collect(Collectors.toSet());

        // 批量查发布人姓名
        Map<String, String> publisherNameMap = new HashMap<>();
        for (Notification n : records) {
            String pid = n.getPublisherId();
            if (pid == null || pid.isBlank()) {
                log.debug("通知 [{}] publisherId 为空，跳过姓名查询", n.getId());
                continue;
            }
            if (publisherNameMap.containsKey(pid)) continue;
            try {
                Result<EmployeeInternalDTO> r = employeeFeignClient.getById(pid);
                if (r != null && r.getData() != null) {
                    publisherNameMap.put(pid, r.getData().getRealName());
                } else {
                    log.warn("查发布人返回空: publisherId={}, result={}", pid, r != null ? r.getMsg() : "null");
                }
            } catch (Exception e) {
                log.warn("Feign 查发布人失败: publisherId={}, msg={}", pid, e.getMessage());
            }
        }
        log.debug("发布人姓名解析: {} 条记录, 解析到 {} 个姓名", records.size(), publisherNameMap.size());

        // 填充 isRead 和 publisherName
        for (Notification n : records) {
            n.setIsRead(readIds.contains(n.getId()));
            n.setPublisherName(publisherNameMap.getOrDefault(n.getPublisherId(), ""));
        }

        return result;
    }

    @Override
    public long unreadCount(String userId) {
        // B65：公告（target_type='all'）的未读由下面那条「没有已读回执」的查询负责，
        // 这里必须排除公告，否则「有未读回执的公告」会被算两次（demo 数据曾出现 8 而非 3）。
        long noticeUnread = notificationUserMapper.selectCount(
                new QueryWrapper<NotificationUser>()
                        .eq("user_id", userId)
                        .eq("is_read", 0)
                        .notInSql("notification_id", ANNOUNCEMENT_IDS));

        long announcementUnread = notificationMapper.selectCount(
                new QueryWrapper<Notification>()
                        .eq("status", 1)
                        .eq("target_type", "all")
                        .notExists("SELECT 1 FROM notification_user nu WHERE nu.notification_id = notification.id AND nu.user_id = '" + userId + "' AND nu.is_read = 1"));

        return noticeUnread + announcementUnread;
    }

    @Override
    public Map<String, Long> unreadCountByType(String userId) {
        // 定向通知未读：notification_user 中 is_read=0 的记录（排除公告，公告单列）
        long noticeUnread = notificationUserMapper.selectCount(
                new QueryWrapper<NotificationUser>()
                        .eq("user_id", userId)
                        .eq("is_read", 0)
                        .notInSql("notification_id", ANNOUNCEMENT_IDS));

        // 公告未读：无 notification_user 记录或 is_read=0
        long announcementUnread = notificationMapper.selectCount(
                new QueryWrapper<Notification>()
                        .eq("status", 1)
                        .eq("target_type", "all")
                        .notExists("SELECT 1 FROM notification_user nu WHERE nu.notification_id = notification.id AND nu.user_id = '" + userId + "' AND nu.is_read = 1"));

        long total = noticeUnread + announcementUnread;

        Map<String, Long> result = new HashMap<>();
        result.put("total", total);
        result.put("notice", noticeUnread);
        result.put("announcement", announcementUnread);
        return result;
    }

    @Override
    @Transactional
    public void markAllRead(String userId) {
        String now = LocalDateTime.now().format(DB_DT);

        // 1. 更新所有 notification_user 中 is_read=0 的定向通知
        notificationUserMapper.update(null,
                new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<NotificationUser>()
                        .eq("user_id", userId)
                        .eq("is_read", 0)
                        .set("is_read", 1)
                        .set("read_at", now));

        // 2. 为公告中没有 notification_user 记录的创建已读记录
        List<Notification> unreadAnnouncements = notificationMapper.selectList(
                new QueryWrapper<Notification>()
                        .eq("status", 1)
                        .eq("target_type", "all")
                        .notExists("SELECT 1 FROM notification_user nu WHERE nu.notification_id = notification.id AND nu.user_id = '" + userId + "'"));

        for (Notification n : unreadAnnouncements) {
            NotificationUser nu = new NotificationUser();
            nu.setId(TokenUtil.newUuid());
            nu.setNotificationId(n.getId());
            nu.setUserId(userId);
            nu.setIsRead(1);
            nu.setReadAt(now);
            notificationUserMapper.insert(nu);
        }

        log.info("一键已读: userId={}, 定向通知已更新 + 公告标记={}条", userId, unreadAnnouncements.size());
    }

    @Override
    @Transactional
    public int markReadByBiz(String bizType, String bizId) {
        if (bizType == null || bizType.isBlank() || bizId == null || bizId.isBlank()) {
            return 0;
        }
        String now = LocalDateTime.now().format(DB_DT);
        // 参数绑定，不拼 SQL；UPDATE notification_user ... WHERE notification_id IN (...)
        int rows = notificationUserMapper.update(null,
                new UpdateWrapper<NotificationUser>()
                        .eq("is_read", 0)
                        // MyBatis-Plus 3.5.16 的 inSql 不带参数重载，这里用 apply 做参数绑定，不拼字符串
                        .apply("notification_id IN (SELECT id FROM notification WHERE biz_type = {0} AND biz_id = {1})",
                                bizType, bizId)
                        .set("is_read", 1)
                        .set("read_at", now));
        log.info("按业务单标记通知已读: bizType={}, bizId={}, rows={}", bizType, bizId, rows);
        return rows;
    }

    private static String blankToNull(String value) {
        return (value == null || value.isBlank()) ? null : value;
    }

    /** 分类归一化：null/空白/all→不筛；notice/announcement/reminder 原样；其它抛业务异常。 */
    private static String normalizeType(String type) {
        if (type == null || type.isBlank()) {
            return null;
        }
        String normalized = type.trim().toLowerCase(Locale.ROOT);
        if ("all".equals(normalized)) {
            return null;
        }
        if ("notice".equals(normalized) || "announcement".equals(normalized) || "reminder".equals(normalized)) {
            return normalized;
        }
        throw new BusinessException("不支持的通知分类");
    }

    @Override
    @Transactional
    public void markRead(String notificationId, String userId) {
        NotificationUser exist = notificationUserMapper.selectOne(
                new QueryWrapper<NotificationUser>()
                        .eq("notification_id", notificationId)
                        .eq("user_id", userId));

        String now = LocalDateTime.now().format(DB_DT);
        if (exist != null) {
            exist.setIsRead(1);
            exist.setReadAt(now);
            notificationUserMapper.updateById(exist);
        } else {
            NotificationUser nu = new NotificationUser();
            nu.setId(TokenUtil.newUuid());
            nu.setNotificationId(notificationId);
            nu.setUserId(userId);
            nu.setIsRead(1);
            nu.setReadAt(now);
            notificationUserMapper.insert(nu);
        }
    }
}
