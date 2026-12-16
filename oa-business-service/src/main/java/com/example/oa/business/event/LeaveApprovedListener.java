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

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/**
 * 请假通过事件消费者（B61）：通知是**副产品**，绝不影响审批结果。
 *
 * <ul>
 *   <li>事务提交后才跑（{@code AFTER_COMMIT}），审批失败事件行已随事务回滚；</li>
 *   <li>消费成功 → {@code domain_event.status=done} + 通知一条；</li>
 *   <li>消费失败 → {@code failed} + {@code retry++} + {@code error}，异常吞掉不外抛；</li>
 *   <li>未做：定时重试（任务书 §八 明确不做），失败事件只留待人工/后续批次重放。</li>
 * </ul>
 */
@Slf4j
@Component
public class LeaveApprovedListener {

    private static final DateTimeFormatter DB_DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final Map<String, String> TYPE_LABELS = Map.of(
            "annual", "年假",
            "sick", "病假",
            "personal", "事假",
            "marriage", "婚假");

    private final DomainEventMapper domainEventMapper;
    private final EmployeeFeignClient employeeFeignClient;
    private final NotificationService notificationService;

    public LeaveApprovedListener(DomainEventMapper domainEventMapper,
                                 EmployeeFeignClient employeeFeignClient,
                                 NotificationService notificationService) {
        this.domainEventMapper = domainEventMapper;
        this.employeeFeignClient = employeeFeignClient;
        this.notificationService = notificationService;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onLeaveApproved(LeaveApprovedEvent event) {
        try {
            deliver(event);
            markDone(event.eventId());
            log.info("leave.approved 已消费: eventId={}, leaveId={}", event.eventId(), event.leaveId());
        } catch (Exception e) {
            markFailed(event.eventId(), e);
            log.warn("leave.approved 消费失败（不影响审批）: eventId={}, leaveId={}, msg={}",
                    event.eventId(), event.leaveId(), e.getMessage());
        }
    }

    /** 发通知给申请人（定向，按申请人 userId）。 */
    void deliver(LeaveApprovedEvent event) {
        String userId = resolveUserId(event.employeeId());
        if (userId == null || userId.isBlank()) {
            throw new BusinessException("申请人账号不存在，通知未发出");
        }

        NotificationPublishDTO dto = new NotificationPublishDTO();
        dto.setTitle("请假审批通过");
        dto.setContent(contentOf(event));
        dto.setType("notice");
        dto.setBizType("leave_result");
        dto.setBizId(event.leaveId());
        dto.setTargetType("specific");
        dto.setTargetMode("subordinates");
        dto.setTargetUserIds(List.of(userId));
        dto.setTargetInfo("请假审批通知");

        String publisherId = (event.approverId() == null || event.approverId().isBlank())
                ? event.employeeId()
                : event.approverId();
        notificationService.publish(publisherId, dto);
    }

    static String contentOf(LeaveApprovedEvent event) {
        return String.format("你的%s（%s ~ %s，共 %s 天）已通过审批。",
                TYPE_LABELS.getOrDefault(event.leaveType(), event.leaveType()),
                event.startDate(), event.endDate(), plainDays(event));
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
            log.error("标记事件失败时又出错: eventId={}", eventId, e);
        }
    }

    private static String plainDays(LeaveApprovedEvent event) {
        Double days = event.days();
        if (days == null) {
            return "-";
        }
        return days == Math.rint(days) ? String.valueOf(days.intValue()) : String.valueOf(days);
    }
}
