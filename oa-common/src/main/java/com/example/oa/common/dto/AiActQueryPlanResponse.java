package com.example.oa.common.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * B121/B124/B126：模型给出的受限数据查询 / 考勤统计计划。
 * <p>
 * 这里只是模型输出协议，不是授权依据：business 会再次校验实体和过滤字段，
 * 丢弃模型给出的 id / department_id / employee_id 条件，并按登录人的 scope 重算范围。
 */
@Data
public class AiActQueryPlanResponse {
    /** self | department | company | unspecified */
    private String requestedScope;
    private String targetDepartmentName;
    /** B126：统计指标 attendance_rate | late_count；普通明细查询为 null */
    private String metric;
    /** B126：统计起止日期（ISO YYYY-MM-DD）；普通明细查询为 null */
    private String dateFrom;
    private String dateTo;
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
