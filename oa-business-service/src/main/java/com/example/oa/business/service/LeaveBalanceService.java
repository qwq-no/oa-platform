package com.example.oa.business.service;

import com.example.oa.business.pojo.entity.LeaveBalance;

import java.math.BigDecimal;
import java.util.List;

/**
 * 请假额度账（B61）。只对 annual 建账/扣减；其它类型不限额，调用方不进来。
 */
public interface LeaveBalanceService {

    /** 取账，缺则按工龄建账（幂等，可安全并发）。 */
    LeaveBalance ensureAccount(String employeeId, String leaveType, int year);

    /** 只读，不建账。 */
    LeaveBalance getAccount(String employeeId, String leaveType, int year);

    /** 批准扣减：乐观锁 + 余额校验，不足报「年假余额不足（剩余 X 天）」。 */
    void deduct(String employeeId, String leaveType, int year, BigDecimal days);

    /** 撤回/撤销回滚：下限 0。 */
    void refund(String employeeId, String leaveType, int year, BigDecimal days);

    List<LeaveBalance> list(String employeeId, Integer year);

    /** 按工龄：满 1 年 5 天 / 满 10 年 10 天 / 满 20 年 15 天，不满 1 年 0 天。 */
    BigDecimal entitlement(String employeeId);
}
