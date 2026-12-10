package com.example.oa.business.service;

import com.example.oa.business.pojo.dto.ActExecuteRequest;
import com.example.oa.business.pojo.dto.ActPlanRequest;
import com.example.oa.business.pojo.vo.ActExecuteResultVO;
import com.example.oa.business.pojo.vo.ActPlanVO;
import com.example.oa.business.pojo.vo.ActStepVO;
import com.example.oa.common.dto.AiActPatch;

import java.util.List;

/**
 * B72：Agent 执行层（方案 → 改 → 授权 → 执行 → 补偿）。
 * <p>
 * 四条纪律：AI 只给方案不执行；授权前必须先预览；执行按步、每步一个账本；
 * 失败停在该步、靠逆操作补偿而不是 DB 回滚。
 */
public interface AgentActService {

    /** 生成方案并落库（{@code proposed}），**不执行业务写操作**。 */
    ActPlanVO createPlan(String employeeId, ActPlanRequest request);

    /** 取方案 + 当前版本每步状态（刷新/重启后可继续）。 */
    ActPlanVO getPlan(String planId, String employeeId);

    /** 对话式修订：一句话 → patch → 应用（revision+1）。 */
    ActPlanVO reviseByText(String planId, String employeeId, String text);

    /** 页面直接改：与 {@link #reviseByText} 共用同一个 apply 逻辑。 */
    ActPlanVO reviseBySteps(String planId, String employeeId, List<AiActPatch> steps);

    /** 授权：生成一次性令牌（含「通过」类动作时必须手输「确认」）。 */
    ActPlanVO authorize(String planId, String employeeId, String confirmText);

    /** 逐条执行（每步独立事务），失败停在该步。 */
    ActExecuteResultVO execute(String planId, String employeeId, String operatorRole, ActExecuteRequest request);

    /** 单动作补偿（只有 {@code leave.apply} 与未读通知可撤回）。 */
    ActStepVO compensate(String actionId, String employeeId, String operatorRole);
}
