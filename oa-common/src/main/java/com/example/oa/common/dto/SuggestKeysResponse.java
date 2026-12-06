package com.example.oa.common.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 英文键建议响应。
 * <p>
 * 只有通过服务端校验、且置信度 ≥ 80 的条目才会出现在 {@code suggestions} 里；
 * 低置信度与格式不合规的条目在 ai-service 就被丢弃，不透传给 business。
 * <p>
 * B23 返工（口径变更）：<b>不产出别名</b>。别名只有"用户手动加"与"跨文件验证后沉淀"两个来源，
 * 模型给的近义词不可靠，所以契约里只有 {@code labelZh} 与 {@code keyEn}。
 */
@Data
public class SuggestKeysResponse {

    private List<Suggestion> suggestions = new ArrayList<>();

    @Data
    public static class Suggestion {
        /** 请求里的中文标签，原样回填（模型自造的标签会被丢弃） */
        private String label;
        /** 英文键，形如 contractNo */
        private String keyEn;
        /** 规范化中文名 */
        private String labelZh;
        /** 置信度 0-100，低于 80 的不会返回 */
        private Integer confidence;
    }
}
