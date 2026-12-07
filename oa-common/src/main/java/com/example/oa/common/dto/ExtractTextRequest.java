package com.example.oa.common.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 文本抽取请求（B34）：把一段人写的文本交给模型，按给定字段摘录值。
 * <p>
 * business 侧已经先用规则跑过一遍，这里送的是"全部字段"——命中过的字段也送，
 * 模型可以纠正规则取错的值（业务层再决定要不要采纳）。
 */
@Data
public class ExtractTextRequest {

    /** 原文；不做截断，调用方保证是一次"一页纸"量级 */
    private String text;

    private List<Field> fields = new ArrayList<>();

    @Data
    public static class Field {
        /** 字段键（模板绑定里的 fieldKey），模型只能从这里面挑 */
        private String key;
        /** 中文标签 */
        private String label;
        /** 该字段的别名（字典里的 synonyms） */
        private List<String> synonyms = new ArrayList<>();
        /**
         * 规则层已经取到的值（B36）：非空时提示词里标记为"已定值"，
         * 模型只在原文有更准确的值时才输出纠正——少一次复述就少一份输出成本。
         */
        private String currentValue;
    }
}
