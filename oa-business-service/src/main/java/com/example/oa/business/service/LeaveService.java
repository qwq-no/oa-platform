package com.example.oa.business.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.example.oa.business.pojo.dto.LeaveApplyDTO;
import com.example.oa.business.pojo.dto.LeaveApproveDTO;
import com.example.oa.business.pojo.entity.LeaveRequest;

import java.util.Map;

public interface LeaveService {
    void apply(String employeeId, LeaveApplyDTO dto);
    IPage<LeaveRequest> myList(String employeeId, String status, int page, int pageSize);
    IPage<LeaveRequest> pendingList(String employeeId, int page, int pageSize);
    void approve(String leaveId, String approverEmployeeId, LeaveApproveDTO dto);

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
}
