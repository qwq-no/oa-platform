package com.example.oa.system.controller;

import com.example.oa.common.result.Result;
import com.example.oa.system.pojo.dto.LoginDTO;
import com.example.oa.system.service.AuthService;
import com.example.oa.system.service.RefreshTokenService;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.WebUtils;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Callable;

@RestController
@RequestMapping("/auth")
public class AuthController {

    private final AuthService authService;
    private final RefreshTokenService refreshTokenService;

    @Value("${app.cookie.secure:false}")
    private boolean cookieSecure;

    public AuthController(AuthService authService, RefreshTokenService refreshTokenService) {
        this.authService = authService;
        this.refreshTokenService = refreshTokenService;
    }

    // ================= 登录 =================
    @PostMapping("/login")
    public Callable<ResponseEntity<?>> login(@RequestBody LoginDTO dto, HttpServletRequest request) {
        String clientIp = request.getRemoteAddr();
        return () -> {
            try {
                Map<String, Object> loginData = authService.login(dto, "web", clientIp);
                String refreshToken = loginData.get("refreshToken").toString();

                ResponseCookie cookie = ResponseCookie.from("refresh_token", refreshToken)
                        .httpOnly(true)
                        .secure(cookieSecure)
                        .path("/")
                        .maxAge(30L * 24 * 3600)
                        .sameSite("Lax")
                        .build();

                Map<String, Object> body = new HashMap<>();
                body.put("accessToken", loginData.get("accessToken"));
                body.put("user", loginData.get("user"));

                return ResponseEntity.ok()
                        .header(HttpHeaders.SET_COOKIE, cookie.toString())
                        .body(Result.success(body));
            } catch (Exception e) {
                return ResponseEntity.ok().body(Result.error(e.getMessage()));
            }
        };
    }

    // ================= 刷新 Token =================
    @PostMapping("/refresh")
    public ResponseEntity<?> refresh(HttpServletRequest request, HttpServletResponse response) {
        Cookie cookie = WebUtils.getCookie(request, "refresh_token");
        if (cookie == null) {
            return ResponseEntity.ok().body(Result.error("请重新登录"));
        }

        Map<String, Object> loginData = refreshTokenService.validateAndRotate(
                cookie.getValue(), request.getRemoteAddr(), "web");
        if (loginData == null) {
            return ResponseEntity.ok().body(Result.error("请重新登录"));
        }

        String newPlain = loginData.get("refreshToken").toString();
        ResponseCookie newCookie = ResponseCookie.from("refresh_token", newPlain)
                .httpOnly(true).secure(cookieSecure).path("/")
                .maxAge(30L * 24 * 3600).sameSite("Lax").build();
        response.addHeader(HttpHeaders.SET_COOKIE, newCookie.toString());

        Map<String, Object> body = new HashMap<>();
        body.put("accessToken", loginData.get("accessToken"));
        body.put("user", loginData.get("user"));

        return ResponseEntity.ok().body(Result.success(body));
    }

    // ================= 动态菜单 =================
    @GetMapping("/menus")
    public Callable<Result<?>> getMenus(HttpServletRequest request) {
        return () -> {
            String userId = (String) request.getAttribute("userId");
            if (userId == null || userId.isBlank()) {
                return Result.error("未登录");
            }
            return Result.success(authService.getMenus(userId));
        };
    }

    // ================= 登出 =================
    @PostMapping("/logout")
    public ResponseEntity<?> logout(HttpServletRequest request, HttpServletResponse response) {
        Cookie cookie = WebUtils.getCookie(request, "refresh_token");
        if (cookie != null) {
            refreshTokenService.revokeByPlain(cookie.getValue());
        }
        ResponseCookie expired = ResponseCookie.from("refresh_token", "")
                .httpOnly(true).secure(cookieSecure).path("/").maxAge(0).sameSite("Lax").build();
        response.addHeader(HttpHeaders.SET_COOKIE, expired.toString());
        return ResponseEntity.ok().body(Result.success());
    }
}
