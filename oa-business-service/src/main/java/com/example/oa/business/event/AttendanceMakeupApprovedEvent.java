package com.example.oa.business.event;

/**
 * 补卡审批通过的应用内事件（B62）：事务提交后触发，携带已落表的事件 ID。
 */
public record AttendanceMakeupApprovedEvent(String eventId,
                                            String makeupId,
                                            String employeeId,
                                            String checkDate,
                                            String checkType,
                                            String approverId) {
}
