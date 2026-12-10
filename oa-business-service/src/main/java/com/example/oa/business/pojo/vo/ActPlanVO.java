package com.example.oa.business.pojo.vo;

import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * B72：方案卡片（给前端 73 的展示口径）。
 * <p>
 * {@code steps} 里的每一步都带 {@code status}：{@code proposed / needs_human / running /
 * executed / failed / compensated}。{@code needsHuman} 是便捷索引，等价于
 * {@code steps[i].status == 'needs_human'}。
 */
@Data
public class ActPlanVO {
    private String planId;
    private String goal;
    private String status;
    private Integer revision;
    private Integer currentStep;
    private String createdAt;
    private String expiresAt;
    private String authorizedAt;
    private String executedAt;
    /** 只在生成/授权响应里返回；GET 方案时为 null（令牌不落前端日志）。 */
    private String authorizeToken;
    /** 令牌过期时间（授权 + 5 分钟），前端倒计时用。 */
    private String authorizeExpiresAt;
    /** 方案里是否含「通过」类动作（含则授权必须手输「确认」）。 */
    private boolean requireConfirm;
    private List<ActStepVO> steps;
    private List<Integer> needsHuman;
    private Map<String, Object> extra;
}
