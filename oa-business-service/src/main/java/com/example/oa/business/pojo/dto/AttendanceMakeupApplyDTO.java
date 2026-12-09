package com.example.oa.business.pojo.dto;

import lombok.Data;

/** 员工发起补卡（B62）。 */
@Data
public class AttendanceMakeupApplyDTO {
    /** yyyy-MM-dd */
    private String checkDate;
    /** check_in / check_out */
    private String checkType;
    private String reason;
    /** reminder=从提醒进 / manual=自己发起；缺省 manual */
    private String source;
}
