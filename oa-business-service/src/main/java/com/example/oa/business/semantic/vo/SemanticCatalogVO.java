package com.example.oa.business.semantic.vo;

import lombok.Data;

import java.util.List;

/**
 * {@code GET /semantic/catalog}：给模型看的语义层说明书。
 * <p>
 * 刻意不含任何 SQL 片段——模型只需要知道"有什么、怎么读"，不需要知道怎么拼 SQL。
 */
@Data
public class SemanticCatalogVO {

    private List<EntityInfo> entities;
    private List<RelationInfo> relations;
    private List<RuleInfo> rules;

    @Data
    public static class EntityInfo {
        private String key;
        private String label;
        private String description;
        private List<String> fields;
    }

    @Data
    public static class RelationInfo {
        private String key;
        private String from;
        private String to;
        private String label;
        private String kind;
    }

    @Data
    public static class RuleInfo {
        private String key;
        private String label;
        /** DSL 生成的人话，如"请假天数 > 3 且 ≤ 7" */
        private String whenText;
        private String thenText;
        private String kind;
        private String scope;
        private String source;
    }
}
