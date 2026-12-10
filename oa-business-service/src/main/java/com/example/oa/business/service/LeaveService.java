package com.example.oa.business.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.example.oa.business.pojo.dto.LeaveApplyDTO;
import com.example.oa.business.pojo.dto.LeaveApproveDTO;
import com.example.oa.business.pojo.entity.LeaveRequest;

import java.util.List;
import java.util.Map;

public interface LeaveService {
    /** 提交请假申请，返回新单 id（{@code leave_request.id}，UUID 字符串）。 */
    String apply(String employeeId, LeaveApplyDTO dto);
    IPage<LeaveRequest> myList(String employeeId, String status, int page, int pageSize);
    IPage<LeaveRequest> pendingList(String employeeId, int page, int pageSize);

    /**
     * 请假单详情（B60）：带 {@code currentLevel / totalLevels / currentLabel / chain}。
     * 可见性 = 申请人本人 / 审批链上的人 /（老单）申请人的直属上级。
     */
    LeaveRequest detail(String leaveId, String employeeId);

    /**
     * 审批（B61 起统一走状态机 + 额度）。
     *
     * @param operatorRole 操作人身份（网关 X-User-Roles 原值），写进 leave_status_log
     */
    void approve(String leaveId, String approverEmployeeId, String operatorRole, LeaveApproveDTO dto);

    /**
     * 申请人撤回/撤销：pending → cancelled（不动额度）；approved → cancelled（回滚额度）。
     */
    void cancel(String leaveId, String employeeId, String operatorRole, String reason);

    /**
     * 请假情况（只读，已批准的请假记录）。
     *
     * @param scope      数据范围: 1=仅个人, 2=管辖内, 3=全公司
     * @param employeeId 当前登录员工 ID
     * @param month      月份筛选（YYYY-MM）
     * @param leaveType  假期类型筛选（可选）
     */
    IPage<Map<String, Object>> approvedList(int scope, String employeeId, String month,
                                            String leaveType, int page, int pageSize);

    /** 我的额度账（B61）。 */
    List<Map<String, Object>> balance(String employeeId, Integer year);
}
