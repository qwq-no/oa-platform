package com.example.oa.business.pojo.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 请假额度账（leave_balance，B61）。本批只对 annual 建账。
 */
@TableName("leave_balance")
@Data
public class LeaveBalance {
    @TableId
    private String id;
    private String employeeId;
    private String leaveType;
    private Integer year;
    private BigDecimal totalDays;
    private BigDecimal usedDays;
    private Integer version;

    public BigDecimal remainingDays() {
        BigDecimal total = totalDays == null ? BigDecimal.ZERO : totalDays;
        BigDecimal used = usedDays == null ? BigDecimal.ZERO : usedDays;
        return total.subtract(used);
    }
}
