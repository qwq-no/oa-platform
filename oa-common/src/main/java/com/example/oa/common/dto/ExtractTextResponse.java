package com.example.oa.common.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 文本抽取响应（B34）。
 * <p>
 * 只放"从原文摘录到"的条目：值必须是原文的子串，模型编造的值在 ai-service 就被丢弃。
 * 找不到的字段不出现（不返回空值条目），由调用方按"未命中"处理。
 */
@Data
public class ExtractTextResponse {

    private List<Item> items = new ArrayList<>();

    @Data
    public static class Item {
        /** 请求里的字段键，原样回填（模型自造的键会被丢弃） */
        private String key;
        /** 从原文摘录的值 */
        private String value;
        /** 置信度 0-100 */
        private Integer confidence;
        /** 原文片段，用于业务层校验"值可定位" */
        private String evidence;
        /**
         * 模型自评：这条是"有标签线索的摘录"（false）还是"纯上下文推断"（true）。
         * <p>
         * 语义类线索（{@code 联系方式 → 手机号}）只有模型判断得了，所以由它给；
         * 业务层在它为 null 时退回词面启发式，且 {@code inferred=true} 一律要求高置信度。
         */
        private Boolean inferred;
    }
}
