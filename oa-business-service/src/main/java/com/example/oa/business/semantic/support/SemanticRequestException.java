package com.example.oa.business.semantic.support;

/**
 * 请求本身不合法（未知实体、非白名单列、跳数超限）。
 * <p>
 * Controller 捕获后回 <b>400</b>：这类错误是调用方传错，既不是 500 也不该被兜底成"服务器内部错误"。
 */
public class SemanticRequestException extends RuntimeException {

    public SemanticRequestException(String message) {
        super(message);
    }
}
