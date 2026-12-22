package com.example.oa.business.pojo.vo;

import lombok.Data;

/**
 * B121/B122/B124：助手受限数据查询的返回体（{@code POST /ai/act/assistant/data-query}）。
 */
@Data
public class AssistantDataQueryVO {
    private boolean refused;
    private String answer;
    /** 模型识别出的请求范围：self | department | company | unspecified */
    private String requestedScope;
    /** 当前登录人的实际数据范围：1=本人，2=本部门及子部门，3=全公司 */
    private int scope;
    private String scopeLabel;
    /** 本次查询的语义实体：employee | attendance_record | leave_request | leave_balance */
    private String entity;
    /** 实体中文名：员工 / 考勤记录 / 请假记录 / 假期额度 */
    private String entityLabel;
    /** 本次实际查询的范围：self | department | company；仅查询成功时有值 */
    private String resultScope;
    /** 本次实际查询范围的中文名：本人 / 本部门及子部门 / 全公司 */
    private String resultScopeLabel;
    /** 本次返回的行数（最多 200） */
    private int rowCount;
    private boolean truncated;
}
