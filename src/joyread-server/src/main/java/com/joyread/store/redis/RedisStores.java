package com.joyread.store.redis;

import com.joyread.common.JsonUtil;
import com.joyread.store.DailyNewCounterRepository;
import com.joyread.store.IdempotencyStore;
import com.joyread.store.JoyReadConfig;
import com.joyread.store.LoginAttemptStore;
import com.joyread.store.QuotaStore;
import com.joyread.store.TokenBlacklist;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.JedisPoolConfig;
import redis.clients.jedis.params.SetParams;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Redis 型存储（对齐《持久化改造方案》5.3 / 5.4 的 Key 规划）：
 *
 * <ul>
 *   <li>{@code jr:jwt:bl:{jti}} String，TTL = 令牌剩余有效期（最少 60 秒）</li>
 *   <li>{@code jr:login:fail:{email}} String(INCR)，TTL 15 分钟；{@code jr:login:lock:{email}} 锁定截止时间</li>
 *   <li>{@code jr:idem:{uid}:{reqId}} String(JSON)，TTL 10 分钟</li>
 *   <li>{@code jr:ai:day:{uid}:{date}} String(INCR) + {@code jr:ai:win:{uid}} ZSET，经 Lua 原子执行</li>
 *   <li>{@code jr:review:new:{uid}:{date}} String(INCR)，TTL 1 天</li>
 * </ul>
 */
public final class RedisStores implements AutoCloseable {

    /** 原子配额脚本：清过期窗口 → 分钟限流 → 每日配额 → 扣减并入窗口，返回 {状态, 剩余}。 */
    private static final String QUOTA_LUA = String.join("\n",
            "local now = tonumber(ARGV[1])",
            "local window = tonumber(ARGV[2])",
            "local maxPerMinute = tonumber(ARGV[3])",
            "local dailyQuota = tonumber(ARGV[4])",
            "local dayTtl = tonumber(ARGV[5])",
            "redis.call('ZREMRANGEBYSCORE', KEYS[2], '-inf', now - window)",
            "if redis.call('ZCARD', KEYS[2]) >= maxPerMinute then",
            "  return {-1, 0}",
            "end",
            "local used = tonumber(redis.call('GET', KEYS[1]) or '0')",
            "if used >= dailyQuota then",
            "  return {-2, 0}",
            "end",
            "used = redis.call('INCR', KEYS[1])",
            "redis.call('EXPIRE', KEYS[1], dayTtl)",
            "redis.call('ZADD', KEYS[2], now, ARGV[6])",
            "redis.call('PEXPIRE', KEYS[2], window)",
            "return {1, dailyQuota - used}");

    private static final long MINUTE_MS = 60_000L;
    private static final long LOGIN_WINDOW_MS = 15L * 60 * 1000;
    private static final long DAY_TTL_SECONDS = 24L * 3600;

    private final JedisPool pool;

    private RedisStores(JedisPool pool) {
        this.pool = pool;
    }

    /** 建立连接并 PING 校验；失败抛 RuntimeException，由装配层决定回退或终止。 */
    public static RedisStores connect(JoyReadConfig config) {
        JedisPoolConfig poolConfig = new JedisPoolConfig();
        poolConfig.setMaxTotal(16);
        poolConfig.setMaxIdle(8);
        poolConfig.setMinIdle(1);
        poolConfig.setTestOnBorrow(true);
        String password = config.redisPassword();
        JedisPool pool = (password == null || password.isBlank())
                ? new JedisPool(poolConfig, config.redisHost(), config.redisPort(), 2_000)
                : new JedisPool(poolConfig, config.redisHost(), config.redisPort(), 2_000, password);
        try (Jedis jedis = pool.getResource()) {
            jedis.ping();
        } catch (RuntimeException e) {
            pool.close();
            throw new IllegalStateException("Redis 连接失败（" + config.redisHost() + ":" + config.redisPort()
                    + "）: " + e.getMessage(), e);
        }
        return new RedisStores(pool);
    }

    public TokenBlacklist tokenBlacklist() {
        return new TokenBlacklist() {
            @Override
            public void revoke(String jti, long ttlMillis) {
                if (jti == null || jti.isBlank()) {
                    return;
                }
                long ttl = Math.max(ttlMillis, MINUTE_MS);
                try (Jedis jedis = pool.getResource()) {
                    jedis.set("jr:jwt:bl:" + jti, "1", SetParams.setParams().px(ttl));
                }
            }

            @Override
            public boolean isRevoked(String jti) {
                if (jti == null || jti.isBlank()) {
                    return false;
                }
                try (Jedis jedis = pool.getResource()) {
                    return jedis.exists("jr:jwt:bl:" + jti);
                }
            }
        };
    }

    public LoginAttemptStore loginAttempts() {
        return new LoginAttemptStore() {
            @Override
            public int incrementFailure(String emailLower) {
                String failKey = "jr:login:fail:" + emailLower;
                try (Jedis jedis = pool.getResource()) {
                    long count = jedis.incr(failKey);
                    if (count == 1L || jedis.pttl(failKey) < 0) {
                        jedis.pexpire(failKey, LOGIN_WINDOW_MS);
                    }
                    return (int) count;
                }
            }

            @Override
            public long lockedUntil(String emailLower) {
                try (Jedis jedis = pool.getResource()) {
                    String raw = jedis.get("jr:login:lock:" + emailLower);
                    if (raw == null) {
                        return 0L;
                    }
                    long until;
                    try {
                        until = Long.parseLong(raw);
                    } catch (NumberFormatException e) {
                        return 0L;
                    }
                    if (until <= System.currentTimeMillis()) {
                        jedis.del("jr:login:lock:" + emailLower);
                        return 0L;
                    }
                    return until;
                }
            }

            @Override
            public void lock(String emailLower, long untilMillis) {
                long ttl = Math.max(1L, untilMillis - System.currentTimeMillis());
                try (Jedis jedis = pool.getResource()) {
                    jedis.set("jr:login:lock:" + emailLower, String.valueOf(untilMillis),
                            SetParams.setParams().px(ttl));
                }
            }

            @Override
            public void reset(String emailLower) {
                try (Jedis jedis = pool.getResource()) {
                    jedis.del("jr:login:fail:" + emailLower, "jr:login:lock:" + emailLower);
                }
            }
        };
    }

    public IdempotencyStore idempotency() {
        return new IdempotencyStore() {
            @Override
            public Optional<Map<String, Object>> find(long userId, String clientRequestId) {
                if (clientRequestId == null || clientRequestId.isBlank()) {
                    return Optional.empty();
                }
                try (Jedis jedis = pool.getResource()) {
                    String raw = jedis.get("jr:idem:" + userId + ":" + clientRequestId);
                    return raw == null || raw.isBlank() ? Optional.empty() : Optional.of(JsonUtil.parseObject(raw));
                }
            }

            @Override
            public void put(long userId, String clientRequestId, Map<String, Object> body, long ttlMillis) {
                if (clientRequestId == null || clientRequestId.isBlank()) {
                    return;
                }
                try (Jedis jedis = pool.getResource()) {
                    jedis.set("jr:idem:" + userId + ":" + clientRequestId, JsonUtil.stringify(body),
                            SetParams.setParams().px(Math.max(1L, ttlMillis)));
                }
            }
        };
    }

    public QuotaStore quota() {
        return new QuotaStore() {
            @SuppressWarnings("unchecked")
            @Override
            public QuotaLease tryAcquire(long userId, int dailyQuota, int maxPerMinute) {
                long now = System.currentTimeMillis();
                String dayKey = "jr:ai:day:" + userId + ":" + LocalDate.now();
                String winKey = "jr:ai:win:" + userId;
                String member = now + ":" + UUID.randomUUID();
                List<?> result;
                try (Jedis jedis = pool.getResource()) {
                    Object raw = jedis.eval(QUOTA_LUA, List.of(dayKey, winKey),
                            List.of(String.valueOf(now), String.valueOf(MINUTE_MS),
                                    String.valueOf(maxPerMinute), String.valueOf(dailyQuota),
                                    String.valueOf(DAY_TTL_SECONDS), member));
                    result = (List<?>) raw;
                }
                int status = result == null || result.isEmpty() ? -2 : ((Number) result.get(0)).intValue();
                if (status == -1) {
                    throw rateLimited();
                }
                if (status != 1) {
                    throw quotaExhausted();
                }
                int remaining = ((Number) result.get(1)).intValue();
                return new QuotaLease(remaining, dayKey, now, member);
            }

            @Override
            public void rollback(long userId, QuotaLease lease) {
                String dayKey = (lease != null && lease.dayKey() != null)
                        ? lease.dayKey()
                        : "jr:ai:day:" + userId + ":" + LocalDate.now();
                try (Jedis jedis = pool.getResource()) {
                    String used = jedis.get(dayKey);
                    if (used != null) {
                        long value = Long.parseLong(used);
                        if (value > 0) {
                            jedis.decr(dayKey);
                        }
                    }
                    if (lease != null && lease.member() != null) {
                        jedis.zrem("jr:ai:win:" + userId, lease.member());
                    }
                }
            }

            @Override
            public int remaining(long userId, int dailyQuota) {
                try (Jedis jedis = pool.getResource()) {
                    String used = jedis.get("jr:ai:day:" + userId + ":" + LocalDate.now());
                    long value = used == null ? 0L : Long.parseLong(used);
                    return (int) Math.max(0L, dailyQuota - value);
                }
            }
        };
    }

    public DailyNewCounterRepository dailyNewCards() {
        return new DailyNewCounterRepository() {
            @Override
            public int get(long userId, LocalDate date) {
                try (Jedis jedis = pool.getResource()) {
                    String raw = jedis.get("jr:review:new:" + userId + ":" + date);
                    return raw == null ? 0 : Integer.parseInt(raw);
                }
            }

            @Override
            public int increment(long userId, LocalDate date) {
                String key = "jr:review:new:" + userId + ":" + date;
                try (Jedis jedis = pool.getResource()) {
                    long count = jedis.incr(key);
                    if (count == 1L || jedis.ttl(key) < 0) {
                        jedis.expire(key, DAY_TTL_SECONDS);
                    }
                    return (int) count;
                }
            }
        };
    }

    @Override
    public void close() {
        pool.close();
    }
}
