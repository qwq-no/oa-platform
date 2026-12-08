package com.example.oa.business.kb.vo;

import lombok.Data;

/** token 用量（B48 成本核算，非流式与 done 事件共用）。 */
@Data
public class KbUsageVO {

    private int promptTokens;
    private int completionTokens;
    private int reasoningTokens;
}
