package com.example.oa.business.semantic.support;

import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * {@code resources/semantic/seed.json} 的内存形态：实体 / 关系 / 规则三段。
 * <p>
 * 字段名刻意与 json 对齐（key/table/pk/label/columns…），少一层映射代码。
 */
@Data
public class SemanticSeed {

    private List<EntitySeed> entities;
    private List<RelationSeed> relations;
    private List<RuleSeed> rules;

    @Data
    public static class EntitySeed {
        /** 实体键 */
        private String key;
        /** 物理表或视图 */
        private String table;
        private String pk;
        private String label;
        private String description;
        private List<String> columns;
    }

    @Data
    public static class RelationSeed {
        private String key;
        private String from;
        private String to;
        /** fk / join_table / recursive */
        private String kind;
        private String fromCol;
        private String toCol;
        private String fragment;
        private String label;
        private String description;
    }

    @Data
    public static class RuleSeed {
        private String key;
        private Map<String, Object> when;
        private Map<String, Object> then;
        private String scope;
        private String label;
        private String source;
        private String kind;
        private Integer priority;
        private String effectiveFrom;
        private String effectiveTo;
        private List<String> supersedes;
    }
}
