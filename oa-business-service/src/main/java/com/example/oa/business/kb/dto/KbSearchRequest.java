package com.example.oa.business.kb.dto;

import lombok.Data;

/** 检索入参：{@code topK} 缺省 10，上限 50（再大对 120 字摘要没意义，也浪费上下文）。 */
@Data
public class KbSearchRequest {

    private String query;
    private Integer topK;
}
