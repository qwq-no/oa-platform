package com.example.oa.business.pojo.dto;

import lombok.Data;

/** 补卡审批（B62）。 */
@Data
public class AttendanceMakeupApproveDTO {
    private Boolean approved;
    private String comment;
}
