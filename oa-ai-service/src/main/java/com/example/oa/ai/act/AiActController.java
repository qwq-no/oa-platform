package com.example.oa.ai.act;

import com.example.oa.ai.client.DeepSeekClient;
import com.example.oa.common.dto.AiActParseRequest;
import com.example.oa.common.dto.AiActParseResponse;
import com.example.oa.common.dto.AiActReviseRequest;
import com.example.oa.common.dto.AiActReviseResponse;
import com.example.oa.common.dto.AiActRouteRequest;
import com.example.oa.common.dto.AiActRouteResponse;
import com.example.oa.common.result.Result;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * B72：Agent 执行层的模型端点——只负责「说人话 → 结构化动作」，不写库、不持有登录态；B105 增加「问 / 办」路由。
 * <p>
 * 两条硬约束沿用 {@code 59} 的教训：<b>关思考</b>（{@code thinking=false}）、
 * 预算只给 {@value #MAX_TOKENS}（开思考会把 150 token 吃光，表现为「什么都解析不出来」）。
 * 判不出就返回 {@code clarify}，<b>绝不猜参数</b>。
 */
@Slf4j
@RestController
@RequestMapping("/ai/act")
@RequiredArgsConstructor
public class AiActController {

    static final int MAX_TOKENS = 150;
    /** B105：路由只要一个 kind，预算压到最小（同样关思考）。 */
    static final int MAX_TOKENS_ROUTE = 60;
    static final int MAX_TEXT = 500;

    private static final String PARSE_PROMPT = """
            你是企业 OA 的动作解析器。把用户一句话解析成白名单里的**一个**动作。
            动作（只有这四个）：
            - leave.apply 提交请假：params {leaveType: annual|sick|personal|marriage, startDate: yyyy-MM-dd, endDate: yyyy-MM-dd, reason}
            - leave.cancel 撤回/撤销请假：params {leaveId, reason}
            - approval.batch 批量处理我的待办：params {}
            - notice.publish 发通知/公告：params {title, content, targetType: specific|all, userIds: []}
            规则：只照抄用户明确给出的值，绝不编造日期、单号、工号、部门；
            解析不出动作或关键参数缺失时，把缺什么写进 clarify（例："请说明请假类型和起止日期"），actionType 留空。
            只输出 JSON，不要解释，例如：
            {"actionType":"leave.apply","params":{"leaveType":"annual","startDate":"2027-12-01","endDate":"2027-12-02","reason":""},"clarify":""}
            """;

    private static final String REVISE_PROMPT = """
            你是 OA 执行方案的修订器。输入是当前步骤 JSON 和用户的一句话，只输出需要修改的步骤。
            规则：
            - 只能改已有步骤（stepNo 必须在输入里存在），不许新增动作类型，不许改动作白名单之外的值；
            - 用户只改了原因时，params 可以省略；用户改了参数时，给出该步完整的 params；
            - 没提到的步骤不要出现在 patch 里。
            只输出 JSON，例如：
            {"patch":[{"stepNo":2,"action":"approval.batch","params":{"items":[{"leaveId":"L1","decision":"approve","comment":"材料后补"}]},"rationale":"用户要求改为通过"}]}
            """;

    private static final String ROUTE_PROMPT = """
            你是企业 OA 助手的路由器。只判断用户这句话是「办事」(act) 还是「提问」(ask)，不要执行任何动作。
            动作白名单：申请请假、撤回请假、批量处理待办（通过/驳回）、发布通知。
            - act：用户明确要求办理一个可执行动作，例如「帮我请三天下周一到周三的年假」「把等我审批的请假都批了」
              「撤回我上个月那张请假单」「发个通知说明天下午停电两小时」。
              只要意图是办事就判 act，即使信息不完整（例如只说「帮我请假」没给日期），后续会再追问细节。
            - ask：其他一切——问制度、查数据、闲聊，以及没有要求办理上述动作的话。
            只输出 JSON，不要解释，例如：
            {"kind":"act"}
            """;

    private final DeepSeekClient deepSeekClient;

    @PostMapping("/parse")
    public Result<AiActParseResponse> parse(@RequestBody(required = false) AiActParseRequest request) {
        AiActParseResponse response = new AiActParseResponse();
        String text = request == null || request.getText() == null ? "" : request.getText().trim();
        if (text.isEmpty()) {
            response.setClarify("请说明要执行什么动作");
            return Result.success(response);
        }
        if (text.length() > MAX_TEXT) {
            text = text.substring(0, MAX_TEXT);
        }
        if (!deepSeekClient.configured()) {
            response.setDegraded(true);
            response.setReason("未配置 DeepSeek API Key");
            response.setClarify("模型不可用，请直接指定动作类型");
            log.warn("未配置 DeepSeek API Key，动作解析降级");
            return Result.success(response);
        }
        long start = System.currentTimeMillis();
        try {
            DeepSeekClient.Completion completion =
                    deepSeekClient.complete(PARSE_PROMPT, "用户：" + text, MAX_TOKENS, false);
            response.setFinishReason(completion.finishReason());
            response.setContentLength(completion.content() == null ? 0 : completion.content().length());
            AiActProtocol.fillParse(completion.content(), response);
        } catch (Exception e) {
            response.setDegraded(true);
            response.setReason("解析调用失败: " + e.getMessage());
            log.warn("动作解析调用失败: {}", e.getMessage());
        }
        log.info("动作解析: actionType={}, clarify={}, degraded={}, finish_reason={}, 正文 {} 字, 耗时 {}ms",
                response.getActionType(), response.getClarify(), response.isDegraded(),
                response.getFinishReason() == null || response.getFinishReason().isBlank()
                        ? "?" : response.getFinishReason(),
                response.getContentLength(), System.currentTimeMillis() - start);
        return Result.success(response);
    }

    @PostMapping("/revise")
    public Result<AiActReviseResponse> revise(@RequestBody(required = false) AiActReviseRequest request) {
        AiActReviseResponse response = new AiActReviseResponse();
        String text = request == null || request.getText() == null ? "" : request.getText().trim();
        if (text.isEmpty()) {
            response.setPatch(java.util.List.of());
            response.setReason("修改意见为空");
            return Result.success(response);
        }
        if (text.length() > MAX_TEXT) {
            text = text.substring(0, MAX_TEXT);
        }
        if (!deepSeekClient.configured()) {
            response.setDegraded(true);
            response.setReason("未配置 DeepSeek API Key");
            response.setPatch(java.util.List.of());
            log.warn("未配置 DeepSeek API Key，方案修订降级");
            return Result.success(response);
        }
        String userPrompt = "原目标：" + nullToEmpty(request.getGoal())
                + "\n当前步骤：" + String.valueOf(request.getSteps())
                + "\n用户修改意见：" + text;
        long start = System.currentTimeMillis();
        try {
            DeepSeekClient.Completion completion =
                    deepSeekClient.complete(REVISE_PROMPT, userPrompt, MAX_TOKENS, false);
            response.setFinishReason(completion.finishReason());
            response.setContentLength(completion.content() == null ? 0 : completion.content().length());
            AiActProtocol.fillRevise(completion.content(), response);
        } catch (Exception e) {
            response.setDegraded(true);
            response.setReason("修订调用失败: " + e.getMessage());
            response.setPatch(java.util.List.of());
            log.warn("方案修订调用失败: {}", e.getMessage());
        }
        log.info("方案修订: patch {} 条, degraded={}, finish_reason={}, 正文 {} 字, 耗时 {}ms",
                response.getPatch() == null ? 0 : response.getPatch().size(), response.isDegraded(),
                response.getFinishReason() == null || response.getFinishReason().isBlank()
                        ? "?" : response.getFinishReason(),
                response.getContentLength(), System.currentTimeMillis() - start);
        return Result.success(response);
    }

    /**
     * B105：一句话 → {@code act} / {@code ask}。
     * <p>
     * 判不出、调用失败、未配置 Key 一律降级为 {@code ask}（degraded=true）；路由只是分发，
     * 不写库、不执行动作，误判成提问不会产生任何副作用。
     */
    @PostMapping("/route")
    public Result<AiActRouteResponse> route(@RequestBody(required = false) AiActRouteRequest request) {
        AiActRouteResponse response = new AiActRouteResponse();
        String text = request == null || request.getText() == null ? "" : request.getText().trim();
        if (text.isEmpty()) {
            response.setKind("ask");
            return Result.success(response);
        }
        if (text.length() > MAX_TEXT) {
            text = text.substring(0, MAX_TEXT);
        }
        if (!deepSeekClient.configured()) {
            response.setKind("ask");
            response.setDegraded(true);
            response.setReason("未配置 DeepSeek API Key");
            log.warn("未配置 DeepSeek API Key，意图路由降级");
            return Result.success(response);
        }
        long start = System.currentTimeMillis();
        int contentLength = 0;
        try {
            DeepSeekClient.Completion completion =
                    deepSeekClient.complete(ROUTE_PROMPT, "用户：" + text, MAX_TOKENS_ROUTE, false);
            contentLength = completion.content() == null ? 0 : completion.content().length();
            AiActProtocol.fillRoute(completion.content(), response);
        } catch (Exception e) {
            response.setKind("ask");
            response.setDegraded(true);
            response.setReason("路由调用失败: " + e.getMessage());
            log.warn("意图路由调用失败: {}", e.getMessage());
        }
        log.info("意图路由: kind={}, degraded={}, 正文 {} 字, 耗时 {}ms",
                response.getKind(), response.isDegraded(), contentLength, System.currentTimeMillis() - start);
        return Result.success(response);
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
