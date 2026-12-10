package com.example.oa.business.pojo.dto;

import com.example.oa.common.dto.AiActPatch;
import lombok.Data;

import java.util.List;

/** B72：页面直接改方案（与对话式修订共用同一个 apply 逻辑）。 */
@Data
public class ActStepsRequest {
    private List<AiActPatch> steps;
}
