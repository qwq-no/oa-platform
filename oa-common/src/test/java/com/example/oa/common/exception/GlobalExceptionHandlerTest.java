package com.example.oa.common.exception;

import com.example.oa.common.result.Result;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.HttpMediaTypeNotSupportedException;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * B83：客户端发错格式（非 JSON 的 Content-Type / 非法 JSON body）应回 200 + code=0 + 可读文案，
 * 而不是落到 Exception 兜底的 500。
 */
@DisplayName("全局异常处理：请求格式类异常不再 500")
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();
    private final MockHttpServletRequest request =
            new MockHttpServletRequest("POST", "/api/attendance/makeup/scan");

    @Test
    @DisplayName("非 JSON 的 Content-Type → 200 + code=0 + 提示要 application/json")
    void 非JSON的ContentType返回200和可读提示() {
        HttpMediaTypeNotSupportedException e = new HttpMediaTypeNotSupportedException(
                MediaType.APPLICATION_FORM_URLENCODED, List.of(MediaType.APPLICATION_JSON));

        ResponseEntity<Result<Void>> resp = handler.handleUnsupportedMediaType(e, request);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp.getBody()).isNotNull();
        assertThat(resp.getBody().getCode()).isZero();
        assertThat(resp.getBody().getMsg())
                .contains("请求格式不对")
                .contains("Content-Type: application/json");
        assertThat(resp.getBody().getData()).isNull();
    }

    @Test
    @DisplayName("body 不是合法 JSON → 200 + code=0 +「请求体不是合法 JSON」")
    void 非法JSON请求体返回200和可读提示() {
        HttpMessageNotReadableException e = new HttpMessageNotReadableException(
                "JSON parse error: Unexpected character",
                new MockHttpInputMessage("{bad".getBytes(StandardCharsets.UTF_8)));

        ResponseEntity<Result<Void>> resp = handler.handleUnreadableBody(e, request);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp.getBody()).isNotNull();
        assertThat(resp.getBody().getCode()).isZero();
        assertThat(resp.getBody().getMsg()).isEqualTo("请求体不是合法 JSON");
    }

    @Test
    @DisplayName("既有分支不受影响：业务异常仍 200 + code=0 + 原文案")
    void 业务异常仍走原分支() {
        Result<Void> body = handler.handleBusiness(new BusinessException("补卡申请已存在"));

        assertThat(body.getCode()).isZero();
        assertThat(body.getMsg()).isEqualTo("补卡申请已存在");
    }

    @Test
    @DisplayName("既有分支不受影响：未知异常仍 500「服务器内部错误」")
    void 未知异常仍是500() {
        ResponseEntity<Result<Void>> resp = handler.handleUnknown(new IllegalStateException("boom"));

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(resp.getBody()).isNotNull();
        assertThat(resp.getBody().getCode()).isZero();
        assertThat(resp.getBody().getMsg()).isEqualTo("服务器内部错误");
    }
}
