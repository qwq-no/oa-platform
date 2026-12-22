package com.example.oa.common.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * B121/B124：模型给出的受限数据查询计划。
 * <p>
 * 这里只是模型输出协议，不是授权依据：business 会再次校验实体和过滤字段，
 * 丢弃模型给出的 id / department_id / employee_id 条件，并按登录人的 scope 重算范围。
 */
@Data
public class AiActQueryPlanResponse {
    /** self | department | company | unspecified */
    private String requestedScope;
    private String targetDepartmentName;
    private Query query;
    private boolean degraded;
    private String reason;

    @Data
    public static class Query {
        private String entity;
        private List<Filter> filters = new ArrayList<>();
        private List<Traverse> traverse = new ArrayList<>();
    }

    @Data
    public static class Filter {
        private String field;
        private String op;
        private Object value;
    }

    @Data
    public static class Traverse {
        private String relation;
        private Integer depth;
    }
}
