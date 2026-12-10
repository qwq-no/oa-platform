package com.example.oa.ai.kb;

import com.example.oa.ai.client.DeepSeekClient;
import com.example.oa.common.dto.KbIntentRequest;
import com.example.oa.common.dto.KbIntentResponse;
import com.example.oa.common.result.Result;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 意图判定（B59）：一次模型调用判出 policy / instance / mixed，并顺带抽实例参数。
 * <p>
 * 两条硬约束（台账 12-08 的 {@code 48} 踩过）：
 * <ol>
 *   <li><b>必须关思考</b>：思考 token 与正文共用 {@code max_tokens}，开思考时预算被思考吃光、
 *       正文 0 字，表面现象是"全判成 policy"。这里固定 {@code thinking=false}；</li>
 *   <li>预算只给 {@value #MAX_TOKENS}：判别任务要的就是一个短 JSON，给多了只会让模型解释自己。</li>
 * </ol>
 * 判不出不抛错——返回 {@code policy + degraded}，调用方按已稳定的检索链路继续。
 */
@Slf4j
@RestController
@RequestMapping("/kb")
@RequiredArgsConstructor
public class KbIntentController {

    static final int MAX_TOKENS = 120;
    static final int MAX_QUESTION = 300;

    private static final String SYSTEM_PROMPT = """
            你是企业 OA 问答的意图判定器。判断用户问题属于哪一类，并抽取问题里**明确给出**的人员与天数。
            类别：
            - policy：问制度、规定、流程、额度、时限怎么规定，例如"请假要提前几天申请"；
            - instance：问某个具体人/部门这一单该谁批，例如"人事组的员工请 5 天假谁批"；
            - mixed：既要规定又要具体人，例如"按规定我要找谁批"。
            抽取规则（没有就留空，绝对不许编造）：
            - employeeNo：问题里直接出现的工号，形如 EMP9006，只照抄；
            - deptName：问题里点名的部门名，原样照抄，如"人事组"；
            - days：问题里给出的请假天数（整数）；
            - leaveType：ANNUAL / SICK / PERSONAL / CASUAL 之一，没提就留空；
            - policyQuery：**只有 mixed 才填**，把"问规定"那半句改写成一句能检索到制度的问题，
              例如"按规定我要找谁批" → "请假审批流程规定"；其它情况留空。
            只输出 JSON，不要解释文字，例如：
            {"intent":"instance","employeeNo":"EMP9006","deptName":"人事组","days":5,"leaveType":"ANNUAL","policyQuery":""}
            """;

    private final DeepSeekClient deepSeekClient;

    @PostMapping("/intent")
    public Result<KbIntentResponse> intent(@RequestBody(required = false) KbIntentRequest request) {
        KbIntentResponse response = new KbIntentResponse();
        String question = request == null || request.getQuestion() == null ? "" : request.getQuestion().trim();
        if (question.isEmpty()) {
            response.setDegraded(true);
            response.setReason("问题为空");
            return Result.success(response);
        }
        if (question.length() > MAX_QUESTION) {
            question = question.substring(0, MAX_QUESTION);
        }
        if (!deepSeekClient.configured()) {
            // 没 Key 时不能把问答链路卡住：默认 policy，与"判不出"同一口径
            response.setDegraded(true);
            response.setReason("未配置 DeepSeek API Key");
            log.warn("未配置 DeepSeek API Key，意图判定降级为 policy");
            return Result.success(response);
        }

        long start = System.currentTimeMillis();
        try {
            DeepSeekClient.Completion completion =
                    deepSeekClient.complete(SYSTEM_PROMPT, "问题：" + question, MAX_TOKENS, false);
            response.setFinishReason(completion.finishReason());
            response.setContentLength(completion.content() == null ? 0 : completion.content().length());
            response.setPromptTokens(completion.usage().promptTokens());
            response.setCompletionTokens(completion.usage().completionTokens());
            KbIntentProtocol.fill(completion.content(), response);
        } catch (Exception e) {
            response.setDegraded(true);
            response.setReason("判定调用失败: " + e.getMessage());
            log.warn("意图判定调用失败，降级为 policy: {}", e.getMessage());
        }
        log.info("意图判定: intent={}, degraded={}, finish_reason={}, 正文 {} 字, token {}/{}, 耗时 {}ms",
                response.getIntent(), response.isDegraded(),
                response.getFinishReason() == null || response.getFinishReason().isBlank()
                        ? "?" : response.getFinishReason(),
                response.getContentLength(), response.getPromptTokens(), response.getCompletionTokens(),
                System.currentTimeMillis() - start);
        return Result.success(response);
    }
}
