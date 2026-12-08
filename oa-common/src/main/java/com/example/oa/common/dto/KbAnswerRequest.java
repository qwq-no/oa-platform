package com.example.oa.common.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 生成请求（B48）。
 * <p>
 * {@code index} 是材料在提示词里的编号（1 起），{@code chunkId} 是数据库块 id；
 * 两者都要带，因为流式输出里模型只标 {@code [1][2]}，business 必须能换算回 chunkId 才能校验引用。
 * <p>
 * {@code stream=true} 时 ai-service 走纯文本提示词（引用用 {@code [n]} 标注）并逐块推 SSE；
 * 非流式走 JSON 提示词，citations 直接给 chunkId。
 */
@Data
public class KbAnswerRequest {

    private String question;
    private List<Material> materials = new ArrayList<>();
    private boolean stream;
    /**
     * 是否开思考（模型侧 {@code thinking}）。关掉时推理 token 不挤占 {@code max_tokens}，
     * 判定必须关；生成由调用方的 {@code deepThink} 决定——开着才有 {@code reasoning_content} 可转发，
     * 但预算要相应放大。
     */
    private boolean deepThink;

    @Data
    public static class Material {
        /** 提示词里的编号，从 1 开始 */
        private int index;
        private Long chunkId;
        private String headingPath;
        private String content;
    }
}
