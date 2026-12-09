package com.example.oa.business.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.example.oa.business.feign.EmployeeFeignClient;
import com.example.oa.business.mapper.LeaveBalanceMapper;
import com.example.oa.business.pojo.dto.EmployeeInternalDTO;
import com.example.oa.business.pojo.entity.LeaveBalance;
import com.example.oa.business.service.LeaveBalanceService;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.result.Result;
import com.example.oa.common.utils.TokenUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Period;
import java.time.format.DateTimeParseException;
import java.util.List;

@Slf4j
@Service
public class LeaveBalanceServiceImpl implements LeaveBalanceService {

    /** 服务不可用/数据缺失时的兜底工龄额度：按最低档 5 天，避免把审批锁死。 */
    private static final BigDecimal DEFAULT_DAYS = new BigDecimal("5");

    private final LeaveBalanceMapper leaveBalanceMapper;
    private final EmployeeFeignClient employeeFeignClient;

    public LeaveBalanceServiceImpl(LeaveBalanceMapper leaveBalanceMapper,
                                   EmployeeFeignClient employeeFeignClient) {
        this.leaveBalanceMapper = leaveBalanceMapper;
        this.employeeFeignClient = employeeFeignClient;
    }

    @Override
    @Transactional
    public LeaveBalance ensureAccount(String employeeId, String leaveType, int year) {
        LeaveBalance exist = getAccount(employeeId, leaveType, year);
        if (exist != null) {
            return exist;
        }

        LeaveBalance balance = new LeaveBalance();
        balance.setId(TokenUtil.newUuid());
        balance.setEmployeeId(employeeId);
        balance.setLeaveType(leaveType);
        balance.setYear(year);
        balance.setTotalDays(entitlement(employeeId));
        balance.setUsedDays(BigDecimal.ZERO);
        balance.setVersion(0);

        leaveBalanceMapper.insertIgnore(balance);
        LeaveBalance created = getAccount(employeeId, leaveType, year);
        if (created == null) {
            // 理论上只有并发删除才会走到这里
            throw new BusinessException("年假额度账创建失败，请重试");
        }
        log.info("年假建账: employeeId={}, year={}, total={}天", employeeId, year, created.getTotalDays());
        return created;
    }

    @Override
    public LeaveBalance getAccount(String employeeId, String leaveType, int year) {
        return leaveBalanceMapper.selectOne(new QueryWrapper<LeaveBalance>()
                .eq("employee_id", employeeId)
                .eq("leave_type", leaveType)
                .eq("year", year));
    }

    @Override
    public void deduct(String employeeId, String leaveType, int year, BigDecimal days) {
        LeaveBalance balance = ensureAccount(employeeId, leaveType, year);
        BigDecimal daysToUse = days == null ? BigDecimal.ZERO : days;
        if (daysToUse.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }

        // 乐观锁：version 冲突重试一次；余额不足直接拒，不写负账
        for (int attempt = 0; attempt < 2; attempt++) {
            BigDecimal remaining = balance.remainingDays();
            if (daysToUse.compareTo(remaining) > 0) {
                throw new BusinessException("年假余额不足（剩余 " + plain(remaining) + " 天）");
            }
            int rows = leaveBalanceMapper.deduct(balance.getId(), daysToUse, safeVersion(balance));
            if (rows == 1) {
                log.info("年假扣减: employeeId={}, year={}, -{}天, 扣后剩余={}天",
                        employeeId, year, plain(daysToUse), plain(remaining.subtract(daysToUse)));
                return;
            }
            LeaveBalance latest = leaveBalanceMapper.selectById(balance.getId());
            if (latest == null) {
                throw new BusinessException("年假额度账不存在");
            }
            log.warn("年假扣减乐观锁冲突，重试: employeeId={}, year={}, version {}→{}",
                    employeeId, year, safeVersion(balance), safeVersion(latest));
            balance = latest;
        }
        throw new BusinessException("额度更新冲突，请重试");
    }

    @Override
    public void refund(String employeeId, String leaveType, int year, BigDecimal days) {
        LeaveBalance balance = getAccount(employeeId, leaveType, year);
        BigDecimal daysToGiveBack = days == null ? BigDecimal.ZERO : days;
        if (balance == null || daysToGiveBack.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }

        for (int attempt = 0; attempt < 2; attempt++) {
            int rows = leaveBalanceMapper.refund(balance.getId(), daysToGiveBack, safeVersion(balance));
            if (rows == 1) {
                log.info("年假回滚: employeeId={}, year={}, +{}天", employeeId, year, plain(daysToGiveBack));
                return;
            }
            LeaveBalance latest = leaveBalanceMapper.selectById(balance.getId());
            if (latest == null) {
                log.warn("年假回滚时账已不存在，忽略: employeeId={}, year={}", employeeId, year);
                return;
            }
            balance = latest;
        }
        throw new BusinessException("额度回滚冲突，请重试");
    }

    @Override
    public List<LeaveBalance> list(String employeeId, Integer year) {
        return leaveBalanceMapper.selectList(new QueryWrapper<LeaveBalance>()
                .eq("employee_id", employeeId)
                .eq(year != null, "year", year)
                .orderByDesc("year"));
    }

    @Override
    public BigDecimal entitlement(String employeeId) {
        LocalDate hireDate = fetchHireDate(employeeId);
        if (hireDate == null) {
            log.warn("查不到入职日期，额度按兜底 {} 天: employeeId={}", plain(DEFAULT_DAYS), employeeId);
            return DEFAULT_DAYS;
        }
        int years = Period.between(hireDate, LocalDate.now()).getYears();
        if (years >= 20) {
            return new BigDecimal("15");
        }
        if (years >= 10) {
            return new BigDecimal("10");
        }
        if (years >= 1) {
            return new BigDecimal("5");
        }
        return BigDecimal.ZERO;
    }

    private LocalDate fetchHireDate(String employeeId) {
        try {
            Result<EmployeeInternalDTO> r = employeeFeignClient.getById(employeeId);
            if (r == null || r.getData() == null || r.getData().getHireDate() == null
                    || r.getData().getHireDate().isBlank()) {
                return null;
            }
            return LocalDate.parse(r.getData().getHireDate());
        } catch (DateTimeParseException e) {
            log.warn("入职日期格式异常: employeeId={}", employeeId);
            return null;
        } catch (Exception e) {
            log.warn("Feign 查员工入职日期失败: employeeId={}, msg={}", employeeId, e.getMessage());
            return null;
        }
    }

    private static int safeVersion(LeaveBalance balance) {
        return balance.getVersion() == null ? 0 : balance.getVersion();
    }

    private static String plain(BigDecimal value) {
        BigDecimal v = value == null ? BigDecimal.ZERO : value.stripTrailingZeros();
        return v.scale() <= 0 ? v.toBigInteger().toString() : v.toPlainString();
    }
}
