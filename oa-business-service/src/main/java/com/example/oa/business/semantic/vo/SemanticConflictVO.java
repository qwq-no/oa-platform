package com.example.oa.business.semantic.vo;

import lombok.Data;

import java.util.List;

/**
 * {@code GET /semantic/rules/conflicts}：当前库里"同 when、不同结论、未声明覆盖"的规则对。
 * 只读诊断，不阻断运行；导入期才会直接失败（{@code D-23}）。
 */
@Data
public class SemanticConflictVO {

    private List<Pair> conflicts;

    @Data
    public static class Pair {
        private String keyA;
        private String keyB;
        private String whenText;
        private String conclusionA;
        private String conclusionB;
    }
}
