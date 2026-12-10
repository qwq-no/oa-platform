package com.example.oa.business.semantic.vo;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 审批链解析结果（B59）。
 * <p>
 * {@code steps} 是<b>规则算出</b>的级序：{@code require[]} 的顺序即审批级顺序，
 * 去重/剔除/空池只影响某一级是否留下，不影响其余级的先后。
 * <p>
 * {@code incomplete=true} 表示链不完整（某级无可用审批人），此时 HTTP 仍是 200 +
 * {@code code=1}——"没人可批"是业务事实，不是服务端错误；{@code warnings} 说明缺在哪一级。
 */
@Data
public class ApprovalChainVO {

    private List<Step> steps = new ArrayList<>();
    private List<Rule> rules = new ArrayList<>();
    private List<Suppressed> suppressed = new ArrayList<>();
    /** 链不完整：有空池级或申请人被剔除后无人可用 */
    private boolean incomplete;
    /** 推导链（一句话，含依据） */
    private String explain;
    private List<String> warnings = new ArrayList<>();

    @Data
    public static class Step {
        /** 审批级序（1 起，跳过的级不占号） */
        private int level;
        /** resolver 原文：dept_manager / parent_dept_manager / role:code / position:文本 */
        private String approver;
        /** 中文名（规则词表翻译） */
        private String label;
        /** any=或签（默认，任一人即可）；all=会签（需全员） */
        private String mode;
        private List<Candidate> candidates = new ArrayList<>();
        /** 本条链依据的 rule_key */
        private String source;
    }

    @Data
    public static class Candidate {
        private String employeeNo;
        private String realName;
        private String deptName;
    }

    @Data
    public static class Rule {
        private String key;
        private String label;
        private String kind;
        private boolean matched;
        private String conclusion;
    }

    @Data
    public static class Suppressed {
        private String key;
        private String by;
        private String reason;
    }
}
