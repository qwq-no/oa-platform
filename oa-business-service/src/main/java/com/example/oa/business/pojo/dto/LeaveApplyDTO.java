package com.example.oa.business.pojo.dto;

import lombok.Data;

@Data
public class LeaveApplyDTO {
    private String leaveType;
    private String startDate;
    private String endDate;
    private String reason;
}
