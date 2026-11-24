package com.example.oa.common.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 语义配对结果。
 * <p>
 * 契约要点：模型只能引用候选编号，{@code quote} 一律由服务端从候选原文回填，
 * 不采信模型返回的文本——这是防编造的结构性保证。
 */
@Data
public class MatchResponse {

    private boolean ok;
    private String message;

    private List<Match> matches = new ArrayList<>();
    private List<String> unrecognized = new ArrayList<>();

    private int promptTokens;
    private int completionTokens;
    private long costMs;

    @Data
    public static class Match {
        private String field;
        private int candidate;
        private String quote;
        private double confidence;
    }
}
