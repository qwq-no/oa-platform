package com.example.oa.business.service;

import com.example.oa.business.pojo.entity.LeaveRequest;

/**
 * 请假生命周期（B61）：状态迁移记账 + 通过事件落表。
 */
public interface LeaveLifecycleService {

    /** 写一条状态迁移日志（每次迁移必写）。 */
    void log(String leaveId, String fromStatus, String toStatus,
             String operatorId, String operatorRole, String reason);

    /** 审批通过：同事务落 domain_event(pending)，提交后由监听器消费。 */
    void emitApproved(LeaveRequest leave, String approverId);
}
