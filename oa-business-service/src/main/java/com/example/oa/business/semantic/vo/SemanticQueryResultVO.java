package com.example.oa.business.semantic.vo;

import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * {@code POST /semantic/query} 的结果：数据 + 路径 + 规则命中 + 一句解释。
 * <p>
 * {@code data} 的键形如 {@code employee.real_name}；同一实体在一次查询里出现两次时，
 * 第二个前缀会带序号（{@code employee2.…}）。
 */
@Data
public class SemanticQueryResultVO {

    private List<Map<String, Object>> data;
    private List<String> path;
    private List<RuleHitVO> rules;
    private List<SuppressedVO> suppressed;
    private String explain;
    /** 结果超过 200 行时为 true（已截断）。 */
    private boolean truncated;

    @Data
    public static class RuleHitVO {
        private String key;
        private String label;
        private boolean matched;
        private String conclusion;
        private String source;
        private String kind;
    }

    @Data
    public static class SuppressedVO {
        private String key;
        private String by;
        private String reason;
    }
}
