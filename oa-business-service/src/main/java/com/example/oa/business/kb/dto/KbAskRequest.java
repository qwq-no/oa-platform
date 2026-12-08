package com.example.oa.business.kb.dto;

import lombok.Data;

/**
 * 问答入参（B48）。
 * <p>
 * {@code stream} 缺省 <b>true</b>：前端（51）按流式接，问答的首字延迟比完整答案重要；
 * 脚本/评测要 JSON 时显式传 {@code stream:false}。
 * <p>
 * {@code deepThink} 只控制是否把上游的 {@code reasoning_content} 转发出去（额外流量，不额外花钱：
 * 思考 token 反正会被计费），业务逻辑不分支。
 */
@Data
public class KbAskRequest {

    private String question;
    /** 召回条数，缺省 20（判定一次能判完的上限），上限 20 */
    private Integer topK = 20;
    private boolean deepThink = false;
    private boolean stream = true;

    public int resolveTopK() {
        if (topK == null) {
            return 20;
        }
        return Math.max(1, Math.min(20, topK));
    }
}
