package com.example.oa.business.pojo.dto;

import lombok.Data;

/** B72：执行（从某一步开始按顺序跑；{@code fromStep} 为空表示从头）。 */
@Data
public class ActExecuteRequest {
    private String authorizeToken;
    private Integer fromStep;
}
