package com.example.oa.business.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.example.oa.business.pojo.entity.AttendanceRecord;

import java.util.Map;

public interface AttendanceService {
    Map<String, Object> checkIn(String employeeId, String ip);
    Map<String, Object> today(String employeeId);

    /**
     * 考勤记录（根据 scope 决定数据范围）。
     *
     * @param scope       数据范围: 1=仅个人, 2=管辖内, 3=全公司
     * @param employeeId  当前登录员工 ID
     * @param deptId      部门筛选（可选，交集，scope=3 时可用）
     * @param checkInType 类型筛选（可选，normal/late）
     */
    IPage<Map<String, Object>> records(int scope, String employeeId, String deptId,
                                       String checkInType, String yearMonth, int page, int pageSize);

    /**
     * 月度统计（B61）：{@code absentDays} 已扣除"已批准请假覆盖的工作日"。
     *
     * @param targetEmployeeId 目标员工；为空时统计本人
     * @param month            YYYY-MM；为空时当月
     * @return workDays / checkedDays / leaveDays / absentDays / absentDates
     */
    Map<String, Object> monthly(int scope, String employeeId, String targetEmployeeId, String month);
}
