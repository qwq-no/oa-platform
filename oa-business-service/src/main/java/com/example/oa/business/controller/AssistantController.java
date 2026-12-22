package com.example.oa.business.controller;

import com.example.oa.business.feign.AiActClient;
import com.example.oa.business.pojo.dto.ActPlanRequest;
import com.example.oa.business.pojo.dto.AssistantRouteRequest;
import com.example.oa.business.pojo.vo.ActPlanVO;
import com.example.oa.business.pojo.vo.AssistantDataQueryVO;
import com.example.oa.business.service.AgentActService;
import com.example.oa.business.service.AssistantDataQueryService;
import com.example.oa.common.annotation.RequirePermission;
import com.example.oa.common.dto.AiActRouteRequest;
import com.example.oa.common.dto.AiActRouteResponse;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.result.Result;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * B105：AI 对话入口路由——一句话先判断是「提问」「查员工数据」还是「办事」；B121 增加受限数据查询入口。
 * <p>
 * 办事直接复用 {@link AgentActService#createPlan}（白名单 / 干跑 / 授权 / 执行全在既有链路里），
 * 本控制器只负责分发，不新写动作逻辑、不执行任何动作。
 */
@Slf4j
@RestController
@RequestMapping("/ai/act/assistant")
@RequiredArgsConstructor
public class AssistantController {

    static final int MAX_TEXT = 500;

    private final AiActClient aiActClient;
    private final AgentActService agentActService;
    private final AssistantDataQueryService assistantDataQueryService;

    /**
     * 路由入口。
     * <p>
     * 返回 {@code data}：{@code {kind:ask}}（路由判提问 / 降级 / 调用失败）、
     * {@code {kind:query}}（命中查询员工数据，本接口不查库，由 {@code data-query} 执行）、
     * {@code {kind:plan, planId, plan}}（办事方案生成成功）、
     * {@code {kind:clarify, text}}（办事但信息不全，原样带业务文案）。
     * 只有业务拒绝（{@link BusinessException}）才转 clarify；系统异常照常抛出。
     */
    @PostMapping("/route")
    @RequirePermission("kb:ask")
    public Result<Map<String, Object>> route(HttpServletRequest request,
                                             @RequestBody(required = false) AssistantRouteRequest body) {
        String text = body == null || body.getText() == null ? "" : body.getText().trim();
        if (text.isEmpty()) {
            return Result.error("请输入内容");
        }
        if (text.length() > MAX_TEXT) {
            return Result.error("一句话不能超过 500 字");
        }
        Map<String, Object> data = new LinkedHashMap<>();
        String kind = routeKind(text);
        if ("query".equals(kind)) {
            data.put("kind", "query");
            return Result.success(data);
        }
        if (!"act".equals(kind)) {
            data.put("kind", "ask");
            return Result.success(data);
        }
        String employeeId = getEmployeeId(request);
        try {
            ActPlanRequest planRequest = new ActPlanRequest();
            planRequest.setGoal(text);
            ActPlanVO plan = agentActService.createPlan(employeeId, planRequest);
            data.put("kind", "plan");
            data.put("planId", plan.getPlanId());
            data.put("plan", plan);
        } catch (BusinessException e) {
            data.put("kind", "clarify");
            data.put("text", e.getMessage());
        }
        return Result.success(data);
    }

    /**
     * B121：受限的员工数据查询。只复用 {@code kb:ask}，不开放 /semantic/query，也不下放 semantic:read；
     * 请求/实际数据范围均在 {@link AssistantDataQueryService} 内按登录态处理。
     */
    @PostMapping("/data-query")
    @RequirePermission("kb:ask")
    public Result<AssistantDataQueryVO> dataQuery(HttpServletRequest request,
                                                  @RequestBody(required = false) AssistantRouteRequest body) {
        String text = body == null || body.getText() == null ? "" : body.getText().trim();
        if (text.isEmpty()) {
            return Result.error("请输入内容");
        }
        if (text.length() > MAX_TEXT) {
            return Result.error("一句话不能超过 500 字");
        }
        return Result.success(assistantDataQueryService.query(getEmployeeId(request), text));
    }

    /** 路由模型调用失败或降级一律当提问，记 warn；白名单只有 act / query，其余都按 ask。 */
    private String routeKind(String text) {
        try {
            AiActRouteRequest routeRequest = new AiActRouteRequest();
            routeRequest.setText(text);
            Result<AiActRouteResponse> result = aiActClient.route(routeRequest);
            AiActRouteResponse response = result == null ? null : result.getData();
            if (response == null || response.isDegraded()) {
                return "ask";
            }
            String kind = response.getKind();
            return "act".equals(kind) || "query".equals(kind) ? kind : "ask";
        } catch (Exception e) {
            log.warn("意图路由调用失败，按提问处理: {}", e.getMessage());
            return "ask";
        }
    }

    private String getEmployeeId(HttpServletRequest request) {
        String eid = request.getHeader("X-Employee-Id");
        if (eid == null || eid.isBlank()) {
            eid = (String) request.getAttribute("employeeId");
        }
        return eid;
    }
}
