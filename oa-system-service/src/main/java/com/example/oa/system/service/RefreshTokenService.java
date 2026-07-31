package com.example.oa.system.service;

import com.example.oa.system.pojo.entity.SysRefreshToken;

import java.util.Map;

public interface RefreshTokenService {
    String createAndSaveRefreshToken(String userId, String deviceInfo, String ip);
    SysRefreshToken validateRefreshToken(String tokenPlain);
    Map<String, Object> validateAndRotate(String oldPlain, String ip, String deviceInfo);
    boolean revokeByPlain(String tokenPlain);
    int revokeAllForUser(String userId);
}
