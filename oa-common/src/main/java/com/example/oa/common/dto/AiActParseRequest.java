package com.example.oa.common.dto;

import lombok.Data;

/** B72：把用户一句话交给 ai-service 解析成白名单动作。 */
@Data
public class AiActParseRequest {
    /** 用户原话（≤500 字）。 */
    private String text;
}
