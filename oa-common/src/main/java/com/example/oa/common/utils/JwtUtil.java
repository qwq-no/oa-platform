package com.example.oa.common.utils;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;
import java.util.Map;

@Component
public class JwtUtil {

    @Value("${jwt.secret:oa-platform-secret-key-min-32-chars!!}")
    private String secretKey;

    @Value("${jwt.ttl-minutes:30}")
    private int ttlMinutes;

    public String generateToken(Map<String, Object> claims) {
        long ttlMillis = ttlMinutes * 60L * 1000;
        return Jwts.builder()
                .setClaims(claims)
                .setExpiration(new Date(System.currentTimeMillis() + ttlMillis))
                .signWith(Keys.hmacShaKeyFor(secretKey.getBytes(StandardCharsets.UTF_8)))
                .compact();
    }

    public Claims parseToken(String token) {
        return Jwts.parser()
                .verifyWith(Keys.hmacShaKeyFor(secretKey.getBytes(StandardCharsets.UTF_8)))
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    public String getStringFromToken(String token, String key) {
        return parseToken(token).get(key, String.class);
    }

    @SuppressWarnings("unchecked")
    public List<String> getListFromToken(String token, String key) {
        return parseToken(token).get(key, List.class);
    }
}
