package com.example.oa.ai.act;

import com.example.oa.ai.client.DeepSeekClient;
import com.example.oa.common.dto.AiActParseRequest;
import com.example.oa.common.dto.AiActParseResponse;
import com.example.oa.common.dto.AiActQueryPlanRequest;
import com.example.oa.common.dto.AiActQueryPlanResponse;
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

import java.time.LocalDate;

/**
 * B72：Agent 执行层的模型端点——只负责「说人话 → 结构化动作」，不写库、不持有登录态；B105 增加「问 / 办」路由；
 * B121 增加员工查询计划解析，B124 扩展到考勤/请假/额度，B126 增加考勤统计计划（仍然不写库、不查库，鉴权在 business）。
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
    /** B121：只输出一个员工查询计划 JSON；关思考、小预算。 */
    static final int MAX_TOKENS_QUERY_PLAN = 240;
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
            你是企业 OA 助手的路由器。只判断用户这句话是「办事」(act)、「提问」(ask) 还是「查系统数据」(query)，不要执行任何动作。
            动作白名单：申请请假、撤回请假、批量处理待办（通过/驳回）、发布通知。
            - act：用户明确要求办理一个可执行动作，例如「帮我请三天下周一到周三的年假」「把等我审批的请假都批了」
              「撤回我上个月那张请假单」「发个通知说明天下午停电两小时」。
              只要意图是办事就判 act，即使信息不完整（例如只说「帮我请假」没给日期），后续会再追问细节。
            - query：用户要查询系统数据库里的员工、考勤打卡、请假记录、假期额度或考勤统计，例如「查一下我们部门的在职员工」
              「我自己的员工信息是什么」「全公司有多少员工」「我这个月有哪些请假记录」「我们部门本月有哪些考勤记录」
              「我还有多少年假」「我这个月迟到几次」「我们部门今天出勤率」「工号 EMP0005 的岗位」。
            - ask：其他一切——问制度（如年假怎么算、请假流程）、一般闲聊，以及没有要求办理上述动作或查询系统数据的话。
            只输出 JSON，不要解释，例如：
            {"kind":"query"}
            """;

    private static final String QUERY_PLAN_PROMPT = """
            你是企业 OA 助手的受限数据查询计划解析器。只输出一个 JSON，不写 SQL、不查数据库、不执行任何动作。
            - query.entity 只能是 employee、attendance_record、leave_request、leave_balance 四者之一；
              query.traverse 必须是 []。
            - 各实体 filters 的 field 白名单：
              employee：real_name、employee_no、position、status；
              attendance_record：real_name、employee_no、check_in_date、check_in_time、check_in_type、time_label；
              leave_request：real_name、employee_no、leave_type、status、start_date、end_date、duration_days；
              leave_balance：real_name、employee_no、leave_type、year、total_days、used_days、remaining_days。
              实体：employee=员工，attendance_record=考勤打卡记录，leave_request=请假记录，leave_balance=假期额度。
            - 枚举：employee.status 用数字 1=在职、0=离职；leave_type 用 annual/sick/personal/marriage；
              leave_request.status 用 pending/approved/rejected/cancelled/closed；check_in_type 用 normal/makeup。
            - filters 每项 {"field","op","value"}。
            - op 只能是 eq、ne、gt、gte、lt、lte、in、not_in、contains（默认 eq）；in/not_in 的 value 是非空数组。
            - 不要输出 id、department_id、employee_id 过滤，后端会按当前登录人的数据范围加上。
            - requestedScope 只能是 "self"（本人）、"department"（本部门/我们部门）或 "company"（全公司）；
              它表示用户在问题里要求的范围，不是登录人的实际数据范围；用户没有明确说范围时用 "unspecified"。
            - targetDepartmentName：只有用户点名了一个具体部门（如“研发部”）才填写该部门名；
              用户说“我们部门/本部门”或没提部门名时填空字符串。
            - 支持两种考勤统计：此时**不要生成 query**，直接输出 metric、dateFrom、dateTo：
              metric="attendance_rate"：出勤率（如“我们今天/本月出勤率”“全公司出勤率”），区间最多 62 天；
              metric="late_count"：迟到次数（如“我这个月迟到几次”“我们部门这个月迟到次数”），区间最多 366 天。
              统计必须给 dateFrom、dateTo（ISO 日期，dateFrom 不晚于 dateTo），并沿用上面的
              requestedScope、targetDepartmentName 规则；模型不计算、不输出任何结果数字。
              例如：{"requestedScope":"department","targetDepartmentName":"","metric":"attendance_rate","dateFrom":"2026-12-01","dateTo":"2026-12-31"}
            - 用户消息会给出“今天：YYYY-MM-DD”，只能据此把相对日期换算为绝对 ISO 日期：
              今天=该日期；本周=本周一~周日；本月=本月1日~月末；不要按其它日期猜测。
              attendance_record 的“本周/本月/今天”用 check_in_date 在对应区间；
              leave_request 的“本周/本月/今天有哪些请假记录”用 start_date 在对应区间；
              leave_balance 是年度额度，不用相对日期过滤；统计的 dateFrom/dateTo 同样按今天换算。
            - “全公司有多少员工/多少条请假记录/多少条考勤记录”这类可用对应实体的明细行数回答的
              “多少/哪些”查询，照常生成该实体的 filters；不要写 COUNT，后端用查询行数回答。
            - 除上述两种考勤统计外，按人汇总、平均值、待办数量等其它聚合问题不要生成明细查询，
              只输出 {"degraded":true,"reason":"需要统计能力"}；不要拿明细行冒充统计，也不要编造 SQL。
            - 只输出 JSON，例如：
            {"requestedScope":"department","targetDepartmentName":"","query":{"entity":"attendance_record","filters":[{"field":"check_in_date","op":"gte","value":"2026-12-01"},{"field":"check_in_date","op":"lte","value":"2026-12-31"}],"traverse":[]}}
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
     * B105：一句话 → {@code act} / {@code ask}；B121 增加 {@code query}。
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

    /**
     * B121/B124：一句话 → 受限数据查询计划（仅限四个实体及各自白名单字段）；不查库、不负责鉴权。
     * <p>
     * 未配置 Key、调用失败或模型输出不合法时 {@code degraded=true}，business 据此不查语义层；
     * 不会退化成无范围全查。
     */
    @PostMapping("/query-plan")
    public Result<AiActQueryPlanResponse> queryPlan(@RequestBody(required = false) AiActQueryPlanRequest request) {
        AiActQueryPlanResponse response = new AiActQueryPlanResponse();
        String text = request == null || request.getText() == null ? "" : request.getText().trim();
        if (text.isEmpty()) {
            response.setDegraded(true);
            response.setReason("查询内容为空");
            return Result.success(response);
        }
        if (text.length() > MAX_TEXT) {
            text = text.substring(0, MAX_TEXT);
        }
        if (!deepSeekClient.configured()) {
            response.setDegraded(true);
            response.setReason("未配置 DeepSeek API Key");
            log.warn("未配置 DeepSeek API Key，员工查询计划降级");
            return Result.success(response);
        }
        String today = request.getToday() == null || request.getToday().isBlank()
                ? LocalDate.now().toString() : request.getToday().trim();
        String userPrompt = "用户问题：" + text
                + "\n登录人的实际数据范围（只作上下文，不是用户请求的范围）：" + nullToEmpty(request.getScopeLabel())
                + "\n本人所在部门名：" + nullToEmpty(request.getDeptName())
                + "\n今天：" + today;
        long start = System.currentTimeMillis();
        try {
            DeepSeekClient.Completion completion = deepSeekClient.complete(
                    QUERY_PLAN_PROMPT, userPrompt, MAX_TOKENS_QUERY_PLAN, false);
            AiActProtocol.fillQueryPlan(completion.content(), response);
        } catch (Exception e) {
            response.setDegraded(true);
            response.setReason("查询计划调用失败: " + e.getMessage());
            response.setQuery(null);
            log.warn("数据查询计划调用失败: {}", e.getMessage());
        }
        log.info("数据查询计划: entity={}, metric={}, requestedScope={}, degraded={}, filters={}, 耗时 {}ms",
                response.getQuery() == null ? null : response.getQuery().getEntity(),
                response.getMetric(),
                response.getRequestedScope(), response.isDegraded(),
                response.getQuery() == null || response.getQuery().getFilters() == null
                        ? 0 : response.getQuery().getFilters().size(),
                System.currentTimeMillis() - start);
        return Result.success(response);
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
