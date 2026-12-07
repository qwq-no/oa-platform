package com.example.oa.business.document.vo;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 文本识别结果（B34）。
 * <p>
 * 界面上的用法：{@code items} 直接填表；{@code unmatched} 是"没找到"的字段（保持空白，不要猜）；
 * {@code inferred} 是模型"没有标签线索、纯靠上下文推出来"的字段，前端要单独标「AI 推断」。
 */
@Data
public class ParseTextResultVO {

    private List<Item> items = new ArrayList<>();

    /** 没有取到值的字段键（按模板字段顺序） */
    private List<String> unmatched = new ArrayList<>();

    /** source=AI 且 inferred=true 的字段键 */
    private List<String> inferred = new ArrayList<>();

    @Data
    public static class Item {
        private String fieldKey;
        private String label;
        private String value;
        /** RULE / AI */
        private String source;
        /** RULE 恒为 100；AI 为模型给出的置信度 */
        private Integer confidence;
        /** 值在原文里的出处 */
        private String evidence;
        /** 只有 AI 纯语义推断才为 true */
        private Boolean inferred;
    }
}
