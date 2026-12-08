package com.example.oa.common.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 生成结果（非流式，B48）。
 * <p>
 * {@code refused=true} 表示模型认为材料不足——business 原样透传成拒答，不做二次判断。
 * {@code citations} 是模型给出的 chunkId，**还没有校验**：真伪由 business 对照候选集合过滤（第六步）。
 */
@Data
public class KbAnswerResponse {

    private String analysis;
    private String answer;
    private List<Long> citations = new ArrayList<>();
    private boolean refused;
    private int promptTokens;
    private int completionTokens;
    private int reasoningTokens;
}
