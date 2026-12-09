package com.joyread.store;

/**
 * JWT 令牌黑名单（Redis 型：{@code jr:jwt:bl:{jti}}，TTL = 令牌剩余有效期，最少 60 秒）。
 */
public interface TokenBlacklist {
    void revoke(String jti, long ttlMillis);

    boolean isRevoked(String jti);
}
