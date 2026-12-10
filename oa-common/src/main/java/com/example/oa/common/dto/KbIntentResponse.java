package com.example.oa.common.dto;

import lombok.Data;

/**
 * 意图判定结果（B59）。
 * <p>
 * {@code intent} 只有三值：{@code policy}（问规定）/ {@code instance}（问"这一单该谁批"）/
 * {@code mixed}（先问规定再问实例）。判不出、JSON 坏、超时、模型不可用一律返回
 * {@code policy} + {@code degraded=true}——默认走已经稳定的检索链路，比猜错意图安全。
 * <p>
 * {@code employeeNo} / {@code deptName} / {@code days} 是**顺带抽取**的实例参数，可为空；
 * 抽不到时由调用方按"当前用户 + 话里提到的部门 + 默认 1 天"回退。
 */
@Data
public class KbIntentResponse {

    private String intent = "policy";
    /** 若问题里点名了工号（如 EMP9006） */
    private String employeeNo;
    /** 若问题里点名了部门（如 人事组） */
    private String deptName;
    /** 若问题里给了天数 */
    private Integer days;
    /** 请假类型（ANNUAL/SICK/...），仅用于解释文案 */
    private String leaveType;
    /** mixed 专用：把"问规定"那半句改写成一句适合检索制度的话；其它情况为空 */
    private String policyQuery;
    /** 判定降级：没启用模型、调用失败、输出不合法 */
    private boolean degraded;
    /** 降级原因（degraded=true 时有值） */
    private String reason;
    /** 上游 finish_reason，便于区分"截断"与"乱输出" */
    private String finishReason;
    /** 模型正文字数（截断时通常为 0 或半截 JSON） */
    private int contentLength;
    private int promptTokens;
    private int completionTokens;
}
