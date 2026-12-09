package com.joyread.store;

import java.util.Map;
import java.util.Optional;

/**
 * 同步幂等缓存（Redis 型：{@code jr:idem:{uid}:{reqId}}，TTL 10 分钟）。
 */
public interface IdempotencyStore {
    Optional<Map<String, Object>> find(long userId, String clientRequestId);

    void put(long userId, String clientRequestId, Map<String, Object> body, long ttlMillis);
}
