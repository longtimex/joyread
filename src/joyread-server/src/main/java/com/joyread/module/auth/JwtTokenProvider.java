package com.joyread.module.auth;

import com.joyread.common.BizException;
import com.joyread.common.ErrorCode;
import com.joyread.common.JsonUtil;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 标准 HS256 JWT 签发、验证与黑名单管理组件
 */
public class JwtTokenProvider {
    private static final String HEADER_B64 = b64Url("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
    private final byte[] secretBytes;
    private final long accessTtlMillis;
    private final long refreshTtlMillis;
    private final Map<String, Long> blacklistedJtis = new ConcurrentHashMap<>();

    public record TokenClaims(long userId, String email, String role, String deviceId, String jti, String tokenType, long expMillis) {}
    public record TokenPair(String accessToken, String refreshToken, String jti, long expiresInSeconds) {}

    public JwtTokenProvider(String secret, long accessTtlSeconds, long refreshTtlSeconds) {
        this.secretBytes = secret.getBytes(StandardCharsets.UTF_8);
        this.accessTtlMillis = accessTtlSeconds * 1000L;
        this.refreshTtlMillis = refreshTtlSeconds * 1000L;
    }

    public TokenPair generateTokenPair(User user, String deviceId) {
        String jti = UUID.randomUUID().toString();
        long now = System.currentTimeMillis();
        String access = sign(user, deviceId, jti, "ACCESS", now + accessTtlMillis);
        String refresh = sign(user, deviceId, jti + "-r", "REFRESH", now + refreshTtlMillis);
        return new TokenPair(access, refresh, jti, accessTtlMillis / 1000L);
    }

    public void revokeJti(String jti, long ttlMillis) {
        if (jti != null && !jti.isBlank()) {
            long now = System.currentTimeMillis();
            if (blacklistedJtis.size() > 1024) {
                blacklistedJtis.entrySet().removeIf(e -> e.getValue() < now);
            }
            blacklistedJtis.put(jti, now + Math.max(ttlMillis, 60_000L));
        }
    }

    public boolean isBlacklisted(String jti) {
        Long exp = blacklistedJtis.get(jti);
        if (exp == null) return false;
        if (exp < System.currentTimeMillis()) {
            blacklistedJtis.remove(jti);
            return false;
        }
        return true;
    }

    public TokenClaims verify(String token, String expectedType) {
        if (token == null || token.isBlank()) {
            throw new BizException(ErrorCode.TOKEN_EXPIRED);
        }
        String[] parts = token.split("\\.");
        if (parts.length != 3) {
            throw new BizException(ErrorCode.TOKEN_EXPIRED, "Token 格式非法");
        }
        String signingInput = parts[0] + "." + parts[1];
        byte[] expectedSig = hmacSha256(signingInput);
        byte[] actualSig;
        try {
            actualSig = Base64.getUrlDecoder().decode(parts[2]);
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.TOKEN_EXPIRED, "Token 签名解码失败");
        }
        if (!MessageDigest.isEqual(expectedSig, actualSig)) {
            throw new BizException(ErrorCode.TOKEN_EXPIRED, "Token 签名校验失败");
        }
        String payloadJson;
        try {
            payloadJson = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.TOKEN_EXPIRED, "Token 载荷解码失败");
        }
        Map<String, Object> payload = JsonUtil.parseObject(payloadJson);
        long exp = JsonUtil.longVal(payload, "exp", 0L);
        if (exp < System.currentTimeMillis()) {
            throw new BizException(ErrorCode.TOKEN_EXPIRED, "Token 已过期");
        }
        String jti = JsonUtil.str(payload, "jti", "");
        if (isBlacklisted(jti)) {
            throw new BizException(ErrorCode.DEVICE_REVOKED);
        }
        String type = JsonUtil.str(payload, "typ", "");
        if (expectedType != null && !expectedType.equals(type)) {
            throw new BizException(ErrorCode.TOKEN_EXPIRED, "Token 类型不匹配");
        }
        return new TokenClaims(
                JsonUtil.longVal(payload, "uid", 0L),
                JsonUtil.str(payload, "email", ""),
                JsonUtil.str(payload, "role", "USER"),
                JsonUtil.str(payload, "dev", ""),
                jti, type, exp
        );
    }

    private String sign(User user, String deviceId, String jti, String tokenType, long expMillis) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("uid", user.getId());
        payload.put("email", user.getEmail());
        payload.put("role", user.getRole());
        payload.put("dev", deviceId);
        payload.put("jti", jti);
        payload.put("typ", tokenType);
        payload.put("exp", expMillis);
        String payloadB64 = b64Url(JsonUtil.stringify(payload).getBytes(StandardCharsets.UTF_8));
        String signingInput = HEADER_B64 + "." + payloadB64;
        String sigB64 = b64Url(hmacSha256(signingInput));
        return signingInput + "." + sigB64;
    }

    private byte[] hmacSha256(String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secretBytes, "HmacSHA256"));
            return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("HMAC-SHA256 error", e);
        }
    }

    private static String b64Url(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
