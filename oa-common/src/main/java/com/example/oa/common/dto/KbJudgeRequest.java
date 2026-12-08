package com.example.oa.common.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 相关性判定请求（B48，跨服务契约）。
 * <p>
 * 一次调用判完一批块，不逐块调用——判定是"整批看相对关系"的任务（块之间是否互补），
 * 而且单次调用的成本与条目数无关的那部分（系统提示词）只付一次。
 */
@Data
public class KbJudgeRequest {

    private String question;
    /** 待判定的候选块，上限 20（与 /kb/ask 的 topK 上限一致） */
    private List<Item> items = new ArrayList<>();

    @Data
    public static class Item {
        private Long chunkId;
        private String headingPath;
        private String content;
    }
}
