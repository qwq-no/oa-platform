package com.example.oa.business.semantic.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * {@code POST /semantic/query} 的入参。
 * <p>
 * {@code entity} 必须是 catalog 里的实体键；{@code filters} 的字段必须在该实体白名单里；
 * {@code traverse} 最多 3 跳。{@code context} 是规则求值的变量（如 {@code duration_days}），
 * 不参与 SQL。
 */
@Data
public class SemanticQueryRequest {

    private String entity;
    private List<Filter> filters;
    private List<Traverse> traverse;

    /** 指定要检查的规则；空 = 全部生效规则。任务书里写作 rule_check。 */
    @JsonAlias("rule_check")
    private List<String> ruleCheck;

    private Map<String, Object> context;

    /** 最多返回行数，默认/上限 200。 */
    private Integer limit;

    @Data
    public static class Filter {
        private String field;
        /** eq/ne/gt/gte/lt/lte/in/not_in/contains */
        private String op;
        private Object value;
    }

    @Data
    public static class Traverse {
        private String relation;
        /** 仅 recursive 关系使用：向上几级，默认 1，上限 5。 */
        private Integer depth;
    }
}
