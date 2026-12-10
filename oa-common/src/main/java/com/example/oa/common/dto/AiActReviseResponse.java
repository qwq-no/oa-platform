package com.example.oa.common.dto;

import lombok.Data;

import java.util.List;

/** B72：对话式修订结果。 */
@Data
public class AiActReviseResponse {
    private List<AiActPatch> patch;
    private boolean degraded;
    private String reason;
    private String finishReason;
    private int contentLength;
}
