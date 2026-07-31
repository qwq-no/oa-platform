package com.example.oa.business.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.example.oa.business.pojo.dto.NotificationPublishDTO;
import com.example.oa.business.pojo.entity.Notification;
import com.example.oa.business.service.NotificationService;
import com.example.oa.common.result.Result;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.concurrent.Callable;

@RestController
@RequestMapping("/notifications")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @PostMapping
    public Callable<Result<Void>> publish(HttpServletRequest request, @RequestBody NotificationPublishDTO dto) {
        return () -> {
            String employeeId = request.getHeader("X-Employee-Id");
            if (employeeId == null || employeeId.isBlank()) {
                employeeId = (String) request.getAttribute("employeeId");
            }
            notificationService.publish(employeeId, dto);
            return Result.success();
        };
    }

    @GetMapping
    public Callable<Result<IPage<Notification>>> list(
            HttpServletRequest request,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize) {
        return () -> {
            String userId = getUserId(request);
            return Result.success(notificationService.list(userId, page, pageSize));
        };
    }

    @GetMapping("/unread-count")
    public Callable<Result<Map<String, Long>>> unreadCount(HttpServletRequest request) {
        return () -> {
            String userId = getUserId(request);
            return Result.success(notificationService.unreadCountByType(userId));
        };
    }

    @PutMapping("/{id}/read")
    public Callable<Result<Void>> markRead(HttpServletRequest request, @PathVariable String id) {
        return () -> {
            notificationService.markRead(id, getUserId(request));
            return Result.success();
        };
    }

    @PutMapping("/read-all")
    public Callable<Result<Map<String, Long>>> markAllRead(HttpServletRequest request) {
        return () -> {
            String userId = getUserId(request);
            notificationService.markAllRead(userId);
            // 一键已读后必然全部清零，直接返回让前端立即消红点
            return Result.success(Map.of("total", 0L, "notice", 0L, "announcement", 0L));
        };
    }

    private String getUserId(HttpServletRequest request) {
        String uid = request.getHeader("X-User-Id");
        if (uid == null || uid.isBlank()) {
            uid = (String) request.getAttribute("userId");
        }
        return uid;
    }
}
