package com.example.oa.common.exception;

import com.example.oa.common.result.Result;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@Slf4j
@org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication(type = org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication.Type.SERVLET)
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(BusinessException.class)
    public Result<Void> handleBusiness(BusinessException e) {
        log.warn("业务异常: {}", e.getMsg());
        return Result.error(e.getMsg());
    }

    @ExceptionHandler(PermissionDeniedException.class)
    public ResponseEntity<Result<Void>> handlePermission(PermissionDeniedException e) {
        log.warn("权限不足: {}", e.getMessage());
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Result.error(e.getMessage()));
    }

    @ExceptionHandler(org.springframework.web.servlet.resource.NoResourceFoundException.class)
    public ResponseEntity<Result<Void>> handleNotFound(org.springframework.web.servlet.resource.NoResourceFoundException e) {
        // 没有对应 handler 的路径（接口已删/写错）应回 404，而不是被下面的兜底包成 500
        log.warn("接口不存在: {}", e.getResourcePath());
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(Result.error("接口不存在"));
    }

    @ExceptionHandler(org.springframework.web.HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<Result<Void>> handleUnsupportedMediaType(
            org.springframework.web.HttpMediaTypeNotSupportedException e,
            jakarta.servlet.http.HttpServletRequest request) {
        // B83：@RequestBody(required = false) 只能容忍空 body，容忍不了「Content-Type 不是 JSON」。
        // 客户端误用表单格式属于请求本身有问题，不该被 Exception 兜底成 500。
        log.warn("请求格式不支持: {} Content-Type={}", request.getRequestURI(), e.getContentType());
        return ResponseEntity.status(HttpStatus.OK)
                .body(Result.error("请求格式不对：该接口需要 Content-Type: application/json"));
    }

    @ExceptionHandler(org.springframework.http.converter.HttpMessageNotReadableException.class)
    public ResponseEntity<Result<Void>> handleUnreadableBody(
            org.springframework.http.converter.HttpMessageNotReadableException e,
            jakarta.servlet.http.HttpServletRequest request) {
        log.warn("请求体不可读: {} ({})", request.getRequestURI(), e.getMessage());
        return ResponseEntity.status(HttpStatus.OK)
                .body(Result.error("请求体不是合法 JSON"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Result<Void>> handleUnknown(Exception e) {
        log.error("系统异常", e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Result.error("服务器内部错误"));
    }
}
