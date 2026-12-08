package com.example.oa.common.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 相关性判定结果（B48）。
 * <p>
 * 模型输出不合法时 ai-service 返回<b>整批 relevant=false</b>（宁可拒答，不许瞎答），
 * 因此 verdicts 的条数可能少于请求条数——调用方必须按 chunkId 对齐，不能按下标。
 */
@Data
public class KbJudgeResponse {

    private List<Verdict> verdicts = new ArrayList<>();
    private Integer promptTokens;
    private Integer completionTokens;

    @Data
    public static class Verdict {
        private Long chunkId;
        private boolean relevant;
        /** 0-1，两位小数 */
        private double score;
        /** 判定理由，≤20 字（超长由服务端截断） */
        private String reason;
    }
}
