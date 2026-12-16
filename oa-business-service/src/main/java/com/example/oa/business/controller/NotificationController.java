package com.example.oa.business.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.example.oa.business.pojo.dto.NotificationPublishDTO;
import com.example.oa.business.pojo.entity.Notification;
import com.example.oa.business.service.NotificationService;
import com.example.oa.common.annotation.OperationLog;
import com.example.oa.common.result.Result;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/notifications")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @PostMapping
    @OperationLog(module = "notification", action = "publish", needIp = true,
            detail = "发布#{#p1.type=='announcement' ? '公告' : '通知'}：#{#p1.title}")
    public Result<Void> publish(HttpServletRequest request, @RequestBody NotificationPublishDTO dto) {
        String employeeId = request.getHeader("X-Employee-Id");
        if (employeeId == null || employeeId.isBlank()) {
            employeeId = (String) request.getAttribute("employeeId");
        }
        notificationService.publish(employeeId, dto);
        return Result.success();
    }

    @GetMapping
    public Result<IPage<Notification>> list(
            HttpServletRequest request,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize,
            @RequestParam(required = false) String type) {
        String userId = getUserId(request);
        return Result.success(notificationService.list(userId, type, page, pageSize));
    }

    @GetMapping("/unread-count")
    public Result<Map<String, Long>> unreadCount(HttpServletRequest request) {
        String userId = getUserId(request);
        return Result.success(notificationService.unreadCountByType(userId));
    }

    @PutMapping("/{id}/read")
    public Result<Void> markRead(HttpServletRequest request, @PathVariable String id) {
        notificationService.markRead(id, getUserId(request));
        return Result.success();
    }

    @PutMapping("/read-all")
    public Result<Map<String, Long>> markAllRead(HttpServletRequest request) {
        String userId = getUserId(request);
        notificationService.markAllRead(userId);
        // 一键已读后必然全部清零，直接返回让前端立即消红点
        return Result.success(Map.of("total", 0L, "notice", 0L, "announcement", 0L));
    }

    private String getUserId(HttpServletRequest request) {
        String uid = request.getHeader("X-User-Id");
        if (uid == null || uid.isBlank()) {
            uid = (String) request.getAttribute("userId");
        }
        return uid;
    }
}
