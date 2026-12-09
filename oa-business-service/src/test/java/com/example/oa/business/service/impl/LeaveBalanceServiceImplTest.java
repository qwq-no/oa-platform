package com.example.oa.business.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.example.oa.business.feign.EmployeeFeignClient;
import com.example.oa.business.mapper.LeaveBalanceMapper;
import com.example.oa.business.pojo.dto.EmployeeInternalDTO;
import com.example.oa.business.pojo.entity.LeaveBalance;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.result.Result;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** B61 额度账：工龄额度、余额不足、扣减、乐观锁重试、回滚。 */
class LeaveBalanceServiceImplTest {

    private LeaveBalanceMapper mapper;
    private EmployeeFeignClient employeeFeignClient;
    private LeaveBalanceServiceImpl service;

    @BeforeEach
    void setUp() {
        mapper = mock(LeaveBalanceMapper.class);
        employeeFeignClient = mock(EmployeeFeignClient.class);
        service = new LeaveBalanceServiceImpl(mapper, employeeFeignClient);
    }

    private void hireDate(String employeeId, LocalDate date) {
        EmployeeInternalDTO dto = new EmployeeInternalDTO();
        dto.setId(employeeId);
        dto.setHireDate(date.toString());
        when(employeeFeignClient.getById(employeeId)).thenReturn(Result.success(dto));
    }

    private LeaveBalance balance(String id, String total, String used, int version) {
        LeaveBalance b = new LeaveBalance();
        b.setId(id);
        b.setEmployeeId("E1");
        b.setLeaveType("annual");
        b.setYear(2026);
        b.setTotalDays(new BigDecimal(total));
        b.setUsedDays(new BigDecimal(used));
        b.setVersion(version);
        return b;
    }

    @Test
    void entitlement_one_year_is_five_days() {
        hireDate("E1", LocalDate.now().minusYears(2).plusDays(1));
        assertEquals(0, new BigDecimal("5").compareTo(service.entitlement("E1")));
    }

    @Test
    void entitlement_ten_years_is_ten_days() {
        hireDate("E1", LocalDate.now().minusYears(10));
        assertEquals(0, new BigDecimal("10").compareTo(service.entitlement("E1")));
    }

    @Test
    void entitlement_twenty_years_is_fifteen_days() {
        hireDate("E1", LocalDate.now().minusYears(20));
        assertEquals(0, new BigDecimal("15").compareTo(service.entitlement("E1")));
    }

    @Test
    void entitlement_under_one_year_is_zero() {
        hireDate("E1", LocalDate.now().minusMonths(3));
        assertEquals(0, BigDecimal.ZERO.compareTo(service.entitlement("E1")));
    }

    @Test
    void entitlement_falls_back_to_five_when_hire_date_missing() {
        when(employeeFeignClient.getById("E1")).thenReturn(Result.success(new EmployeeInternalDTO()));
        assertEquals(0, new BigDecimal("5").compareTo(service.entitlement("E1")));
    }

    @Test
    void ensure_account_creates_once_then_reuses() {
        hireDate("E1", LocalDate.now().minusYears(2).plusDays(1));
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(null, balance("lb1", "5", "0", 0), balance("lb1", "5", "0", 0));
        when(mapper.insertIgnore(any(LeaveBalance.class))).thenReturn(1);

        LeaveBalance created = service.ensureAccount("E1", "annual", 2026);

        ArgumentCaptor<LeaveBalance> captor = ArgumentCaptor.forClass(LeaveBalance.class);
        verify(mapper).insertIgnore(captor.capture());
        assertEquals(0, new BigDecimal("5").compareTo(captor.getValue().getTotalDays()));
        assertEquals(Integer.valueOf(2026), captor.getValue().getYear());
        assertEquals("lb1", created.getId());
    }

    @Test
    void deduct_rejects_over_balance_with_remaining_text() {
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(balance("lb1", "5", "2", 0));

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.deduct("E1", "annual", 2026, new BigDecimal("4")));

        assertTrue(e.getMsg().contains("年假余额不足（剩余 3 天）"), e.getMsg());
        verify(mapper, never()).deduct(any(), any(), anyInt());
    }

    @Test
    void deduct_success_passes_current_version() {
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(balance("lb1", "5", "2", 7));
        when(mapper.deduct("lb1", new BigDecimal("2"), 7)).thenReturn(1);

        service.deduct("E1", "annual", 2026, new BigDecimal("2"));

        verify(mapper).deduct("lb1", new BigDecimal("2"), 7);
    }

    @Test
    void deduct_retries_once_on_version_conflict() {
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(balance("lb1", "5", "0", 0));
        when(mapper.deduct("lb1", new BigDecimal("1"), 0)).thenReturn(0);
        when(mapper.selectById("lb1")).thenReturn(balance("lb1", "5", "0", 1));
        when(mapper.deduct("lb1", new BigDecimal("1"), 1)).thenReturn(1);

        service.deduct("E1", "annual", 2026, new BigDecimal("1"));

        verify(mapper, times(2)).deduct(eq("lb1"), eq(new BigDecimal("1")), anyInt());
    }

    @Test
    void deduct_gives_up_after_second_conflict() {
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(balance("lb1", "5", "0", 0));
        when(mapper.deduct("lb1", new BigDecimal("1"), 0)).thenReturn(0);
        when(mapper.selectById("lb1")).thenReturn(balance("lb1", "5", "0", 1));
        when(mapper.deduct("lb1", new BigDecimal("1"), 1)).thenReturn(0);

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.deduct("E1", "annual", 2026, new BigDecimal("1")));
        assertEquals("额度更新冲突，请重试", e.getMsg());
    }

    @Test
    void refund_passes_version_and_ignores_missing_account() {
        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(balance("lb1", "5", "5", 3));
        when(mapper.refund("lb1", new BigDecimal("5"), 3)).thenReturn(1);

        service.refund("E1", "annual", 2026, new BigDecimal("5"));
        verify(mapper).refund("lb1", new BigDecimal("5"), 3);

        when(mapper.selectOne(any(QueryWrapper.class))).thenReturn(null);
        service.refund("E1", "annual", 2026, new BigDecimal("5"));
    }
}
