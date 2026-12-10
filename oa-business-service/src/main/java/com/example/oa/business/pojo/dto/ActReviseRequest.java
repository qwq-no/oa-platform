package com.example.oa.business.pojo.dto;

import lombok.Data;

/** B72：对话式修订（{@code POST /ai/act/plan/{id}/revise}）。 */
@Data
public class ActReviseRequest {
    /** 用户这一句话，例如「把第 2 步改成通过，他会后补材料」。 */
    private String text;
}
