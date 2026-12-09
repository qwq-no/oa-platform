package com.example.oa.business.event;

/**
 * 请假审批通过的应用内事件（B61）：事务提交后触发，携带已落表的事件 ID。
 */
public record LeaveApprovedEvent(String eventId,
                                 String leaveId,
                                 String employeeId,
                                 String leaveType,
                                 String startDate,
                                 String endDate,
                                 Double days,
                                 String approverId) {
}
