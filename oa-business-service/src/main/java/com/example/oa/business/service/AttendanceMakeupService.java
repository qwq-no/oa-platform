package com.example.oa.business.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.example.oa.business.pojo.dto.AttendanceMakeupApplyDTO;
import com.example.oa.business.pojo.dto.AttendanceMakeupApproveDTO;
import com.example.oa.business.pojo.dto.AttendanceMakeupScanDTO;

import java.util.Map;

/**
 * 考勤补卡闭环（B62）：月扫提醒 → 员工发起 → 直属上级审批 → 补 attendance_record。
 */
public interface AttendanceMakeupService {

    /** 缺卡扫描：只发提醒通知，不建单（管理员触发）。 */
    Map<String, Object> scan(AttendanceMakeupScanDTO dto, String operatorId);

    /** 员工发起补卡，返回新单 id。 */
    String apply(String employeeId, AttendanceMakeupApplyDTO dto);

    /**
     * 可补卡清单（B90）：近 {@code days} 天里，缺哪种卡的候选。
     * 只读，不建单；能不能补仍由 {@link #apply} 判定。
     */
    Map<String, Object> candidates(String employeeId, Integer days);

    /** 本人撤销（仅 pending）。 */
    void cancel(String makeupId, String employeeId, String operatorRole, String reason);

    /** 直属上级审批；通过时插一条 {@code attendance_record(check_in_type='makeup')}。 */
    void approve(String makeupId, String approverId, String operatorRole, AttendanceMakeupApproveDTO dto);

    /** 我的补卡单（可按状态过滤）。 */
    IPage<Map<String, Object>> myList(String employeeId, String status, int page, int pageSize);

    /** 待我审批的补卡单（直属下属的 pending）。 */
    IPage<Map<String, Object>> pendingList(String employeeId, int page, int pageSize);
}
