package com.example.oa.business.kb.service;

import com.example.oa.business.kb.client.KbModelClient;
import com.example.oa.common.dto.KbIntentRequest;
import com.example.oa.common.dto.KbIntentResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;

/**
 * 意图判定与降级（B59）。
 * <p>
 * 三态：{@code policy}（问规定，走原来的检索链路）、{@code instance}（问这一单该谁批）、
 * {@code mixed}（先规定后实例）。以下情况一律降级成 {@code policy}，<b>绝不因为判定本身把问答打断</b>：
 * <ul>
 *   <li>没有 {@code semantic:read} 权限：实例答案要读人员数据，没权限就不能给，只提示一句；</li>
 *   <li>模型超时 / 调用失败 / 输出不是合法 JSON（ai-service 已把这类收成 degraded）；</li>
 *   <li>判出的 intent 不在三值之内。</li>
 * </ul>
 * 日志统一带 {@code intent=policy(degraded)}，与 12-08 {@code 48} 的排障口径一致。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KbIntentService {

    /** 语义层的只读权限；实例答案里的每个人名都要能追溯到 resolver 的候选池 */
    static final String SEMANTIC_READ = "semantic:read";

    private final KbModelClient modelClient;

    /** @param note 非空时要追加到答案末尾的用户可读提示（例如"无权查询人员数据"） */
    public record Decision(String intent, String employeeNo, String deptName, Integer days,
                           String leaveType, String policyQuery, boolean degraded, String note) {

        public boolean instanceOnly() {
            return "instance".equals(intent);
        }

        public boolean mixed() {
            return "mixed".equals(intent);
        }

        public boolean wantsInstance() {
            return instanceOnly() || mixed();
        }
    }

    public Decision decide(String question, List<String> permissions) {
        if (permissions == null || !permissions.contains(SEMANTIC_READ)) {
            log.info("意图判定: intent=policy(degraded)，原因=无 {} 权限，问题「{}」", SEMANTIC_READ, question);
            return new Decision("policy", null, null, null, null, null, false, "无权查询人员数据，已按制度检索回答");
        }
        if (question == null || question.isBlank()) {
            return new Decision("policy", null, null, null, null, null, false, null);
        }
        try {
            KbIntentResponse response = modelClient.intent(request(question));
            if (response == null) {
                return degraded(question, "判定返回空");
            }
            String intent = response.getIntent() == null ? "" : response.getIntent().trim().toLowerCase(Locale.ROOT);
            if (!List.of("policy", "instance", "mixed").contains(intent)) {
                return degraded(question, "intent 非法: " + response.getIntent());
            }
            String note = response.isDegraded() ? "意图判定降级，已按制度检索回答" : null;
            Decision decision = new Decision(intent, response.getEmployeeNo(), response.getDeptName(),
                    response.getDays(), response.getLeaveType(), response.getPolicyQuery(), response.isDegraded(), note);
            log.info("意图判定: intent={}{}，finish_reason={}，正文 {} 字，参数 employeeNo={}, dept={}, days={}，问题「{}」",
                    intent, response.isDegraded() ? "(degraded)" : "",
                    response.getFinishReason() == null || response.getFinishReason().isBlank()
                            ? "?" : response.getFinishReason(),
                    response.getContentLength(), decision.employeeNo(), decision.deptName(),
                    decision.days(), question);
            return decision;
        } catch (Exception e) {
            return degraded(question, e.getMessage());
        }
    }

    private Decision degraded(String question, String reason) {
        log.warn("意图判定: intent=policy(degraded)，原因={}，问题「{}」", reason, question);
        return new Decision("policy", null, null, null, null, null, true, "意图判定降级，已按制度检索回答");
    }

    private static KbIntentRequest request(String question) {
        KbIntentRequest request = new KbIntentRequest();
        request.setQuestion(question);
        return request;
    }
}
