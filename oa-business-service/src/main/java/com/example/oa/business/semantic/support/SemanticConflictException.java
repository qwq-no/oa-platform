package com.example.oa.business.semantic.support;

/**
 * 规则集存在"同 when、不同结论、且未声明覆盖"的冲突（{@code D-23}）。
 * <p>
 * 载入期抛出：不许静默按优先级挑一条，宁可导入失败。
 */
public class SemanticConflictException extends RuntimeException {

    public SemanticConflictException(String message) {
        super(message);
    }
}
