package com.example.oa.business.controller;

import com.example.oa.business.pojo.dto.ActAuthorizeRequest;
import com.example.oa.business.pojo.dto.ActExecuteRequest;
import com.example.oa.business.pojo.dto.ActPlanRequest;
import com.example.oa.business.pojo.dto.ActReviseRequest;
import com.example.oa.business.pojo.dto.ActStepsRequest;
import com.example.oa.business.pojo.vo.ActExecuteResultVO;
import com.example.oa.business.pojo.vo.ActPlanVO;
import com.example.oa.business.pojo.vo.ActStepVO;
import com.example.oa.business.service.AgentActService;
import com.example.oa.common.annotation.OperationLog;
import com.example.oa.common.result.Result;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

/**
 * B72：Agent 执行层（方案对象为中心）。
 * <p>
 * 路径按 plans/72 §五：生成 → 改 → 授权 → 执行 → 补偿；
 * 身份一律取当前登录头（{@code X-Employee-Id}），执行时再过一遍原有权限校验。
 */
@RestController
@RequestMapping("/ai/act")
public class AgentActController {

    private final AgentActService agentActService;

    public AgentActController(AgentActService agentActService) {
        this.agentActService = agentActService;
    }

    /** 生成方案：{@code {actionType, params}} 或 {@code {goal}}，落库不执行。 */
    @PostMapping("/plan")
    @OperationLog(module = "ai.action", action = "plan", needIp = false, detail = "生成 Agent 方案")
    public Result<ActPlanVO> createPlan(HttpServletRequest request, @RequestBody ActPlanRequest body) {
        return Result.success(agentActService.createPlan(getEmployeeId(request), body));
    }

    /** 方案 + 每步状态（刷新/重启后可继续）。 */
    @GetMapping("/plan/{id}")
    public Result<ActPlanVO> getPlan(HttpServletRequest request, @PathVariable String id) {
        return Result.success(agentActService.getPlan(id, getEmployeeId(request)));
    }

    /** 对话式修订：一句话 → patch → revision+1。 */
    @PostMapping("/plan/{id}/revise")
    @OperationLog(module = "ai.action", action = "revise", needIp = false, detail = "对话式改方案")
    public Result<ActPlanVO> revise(HttpServletRequest request, @PathVariable String id,
                                    @RequestBody(required = false) ActReviseRequest body) {
        String text = body == null ? null : body.getText();
        return Result.success(agentActService.reviseByText(id, getEmployeeId(request), text));
    }

    /** 页面直接改：与对话式修订共用同一个 apply 逻辑。 */
    @PatchMapping("/plan/{id}/steps")
    @OperationLog(module = "ai.action", action = "revise-steps", needIp = false, detail = "直接修改方案步骤")
    public Result<ActPlanVO> reviseSteps(HttpServletRequest request, @PathVariable String id,
                                         @RequestBody ActStepsRequest body) {
        return Result.success(agentActService.reviseBySteps(id, getEmployeeId(request),
                body == null ? null : body.getSteps()));
    }

    /** 授权：含「通过」类动作时必须手输「确认」，返回一次性令牌。 */
    @PostMapping("/plan/{id}/authorize")
    @OperationLog(module = "ai.action", action = "authorize", needIp = true, detail = "授权 Agent 方案")
    public Result<ActPlanVO> authorize(HttpServletRequest request, @PathVariable String id,
                                       @RequestBody(required = false) ActAuthorizeRequest body) {
        return Result.success(agentActService.authorize(id, getEmployeeId(request),
                body == null ? null : body.getConfirmText()));
    }

    /** 逐条执行：每步独立事务，失败停在该步。 */
    @PostMapping("/plan/{id}/execute")
    @OperationLog(module = "ai.action", action = "execute", needIp = true, detail = "执行 Agent 方案")
    public Result<ActExecuteResultVO> execute(HttpServletRequest request, @PathVariable String id,
                                              @RequestBody ActExecuteRequest body) {
        return Result.success(agentActService.execute(id, getEmployeeId(request),
                getRoles(request), body));
    }

    /** 单动作补偿：请假可撤回；审批不可撤回（code=0 写明原因）。 */
    @PostMapping("/action/{id}/compensate")
    @OperationLog(module = "ai.action", action = "compensate", needIp = true, detail = "撤回 Agent 动作")
    public Result<ActStepVO> compensate(HttpServletRequest request, @PathVariable String id) {
        return Result.success(agentActService.compensate(id, getEmployeeId(request), getRoles(request)));
    }

    private String getEmployeeId(HttpServletRequest request) {
        String eid = request.getHeader("X-Employee-Id");
        if (eid == null || eid.isBlank()) {
            eid = (String) request.getAttribute("employeeId");
        }
        return eid;
    }

    private String getRoles(HttpServletRequest request) {
        String roles = request.getHeader("X-User-Roles");
        if (roles == null || roles.isBlank()) {
            Object attr = request.getAttribute("roles");
            roles = attr == null ? null : attr.toString();
        }
        return roles;
    }
}
