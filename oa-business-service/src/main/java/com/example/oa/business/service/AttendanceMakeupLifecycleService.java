package com.example.oa.business.service;

import com.example.oa.business.pojo.entity.AttendanceMakeup;

/**
 * 补卡生命周期（B62）：状态迁移记账 + 通过事件落表。与 {@link LeaveLifecycleService} 同一套做法。
 */
public interface AttendanceMakeupLifecycleService {

    /** 写一条状态迁移日志（每次迁移必写）。 */
    void log(String makeupId, String fromStatus, String toStatus,
             String operatorId, String operatorRole, String reason);

    /** 审批通过：同事务落 domain_event(pending)，提交后由监听器消费。 */
    void emitApproved(AttendanceMakeup makeup, String approverId);
}
