package com.example.oa.common.dto;

import lombok.Data;

/** B105：把用户一句话交给 ai-service 判断是「提问」还是「办事」。 */
@Data
public class AiActRouteRequest {
    /** 用户原话（≤500 字）。 */
    private String text;
}
