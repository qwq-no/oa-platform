package com.example.oa.business.pojo.dto;

import lombok.Data;

import java.util.List;

/** 缺卡扫描（B62）：month 为空时扫上月；employeeIds 为空表示全员。 */
@Data
public class AttendanceMakeupScanDTO {
    /** yyyy-MM */
    private String month;
    private List<String> employeeIds;
}
