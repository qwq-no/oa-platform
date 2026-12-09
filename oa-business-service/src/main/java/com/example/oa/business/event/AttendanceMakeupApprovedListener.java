package com.example.oa.business.event;

import com.example.oa.business.feign.EmployeeFeignClient;
import com.example.oa.business.mapper.DomainEventMapper;
import com.example.oa.business.pojo.dto.EmployeeInternalDTO;
import com.example.oa.business.pojo.dto.NotificationPublishDTO;
import com.example.oa.business.pojo.entity.DomainEvent;
import com.example.oa.business.service.NotificationService;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.result.Result;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/**
 * 补卡通过事件消费者（B62）：通知是**副产品**，绝不影响审批结果。做法同 {@link LeaveApprovedListener}。
 */
@Slf4j
@Component
public class AttendanceMakeupApprovedListener {

    private static final DateTimeFormatter DB_DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final Map<String, String> TYPE_LABELS = Map.of(
            "check_in", "签到",
            "check_out", "签退");

    private final DomainEventMapper domainEventMapper;
    private final EmployeeFeignClient employeeFeignClient;
    private final NotificationService notificationService;

    public AttendanceMakeupApprovedListener(DomainEventMapper domainEventMapper,
                                            EmployeeFeignClient employeeFeignClient,
                                            NotificationService notificationService) {
        this.domainEventMapper = domainEventMapper;
        this.employeeFeignClient = employeeFeignClient;
        this.notificationService = notificationService;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onMakeupApproved(AttendanceMakeupApprovedEvent event) {
        try {
            deliver(event);
            markDone(event.eventId());
            log.info("attendance.makeup.approved 已消费: eventId={}, makeupId={}", event.eventId(), event.makeupId());
        } catch (Exception e) {
            markFailed(event.eventId(), e);
            log.warn("attendance.makeup.approved 消费失败（不影响审批）: eventId={}, makeupId={}, msg={}",
                    event.eventId(), event.makeupId(), e.getMessage());
        }
    }

    /** 发通知给申请人（定向，按申请人 userId）。 */
    void deliver(AttendanceMakeupApprovedEvent event) {
        String userId = resolveUserId(event.employeeId());
        if (userId == null || userId.isBlank()) {
            throw new BusinessException("申请人账号不存在，通知未发出");
        }

        NotificationPublishDTO dto = new NotificationPublishDTO();
        dto.setTitle("补卡审批通过");
        dto.setContent(contentOf(event));
        dto.setType("notice");
        dto.setTargetType("specific");
        dto.setTargetMode("subordinates");
        dto.setTargetUserIds(List.of(userId));
        dto.setTargetInfo("补卡审批通知");

        String publisherId = (event.approverId() == null || event.approverId().isBlank())
                ? event.employeeId()
                : event.approverId();
        notificationService.publish(publisherId, dto);
    }

    /** 例：「11 月 12 日签到补卡已通过，考勤已补记。」 */
    static String contentOf(AttendanceMakeupApprovedEvent event) {
        LocalDate date = LocalDate.parse(event.checkDate());
        return String.format("%d 月 %d 日%s补卡已通过，考勤已补记。",
                date.getMonthValue(), date.getDayOfMonth(),
                TYPE_LABELS.getOrDefault(event.checkType(), event.checkType()));
    }

    private String resolveUserId(String employeeId) {
        try {
            Result<EmployeeInternalDTO> r = employeeFeignClient.getById(employeeId);
            if (r == null || r.getData() == null) {
                return null;
            }
            return r.getData().getUserId();
        } catch (Exception e) {
            throw new BusinessException("查申请人账号失败: " + e.getMessage());
        }
    }

    private void markDone(String eventId) {
        DomainEvent stored = domainEventMapper.selectById(eventId);
        if (stored == null) {
            log.warn("事件行不存在，跳过标记 done: eventId={}", eventId);
            return;
        }
        stored.setStatus("done");
        stored.setError(null);
        stored.setProcessedAt(LocalDateTime.now().format(DB_DT));
        domainEventMapper.updateById(stored);
    }

    private void markFailed(String eventId, Exception cause) {
        try {
            DomainEvent stored = domainEventMapper.selectById(eventId);
            if (stored == null) {
                return;
            }
            stored.setStatus("failed");
            stored.setRetry((stored.getRetry() == null ? 0 : stored.getRetry()) + 1);
            String msg = cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
            stored.setError(msg.length() > 500 ? msg.substring(0, 500) : msg);
            domainEventMapper.updateById(stored);
        } catch (Exception e) {
            log.error("标记补卡事件失败时又出错: eventId={}", eventId, e);
        }
    }
}
