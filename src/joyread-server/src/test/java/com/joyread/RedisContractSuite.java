package com.joyread;

import com.joyread.common.BizException;
import com.joyread.server.JoyReadContext;
import com.joyread.store.JoyReadConfig;
import com.joyread.store.QuotaStore;
import com.joyread.store.Repositories;
import com.joyread.store.jdbc.Db;
import com.joyread.store.jdbc.JdbcStores;
import com.joyread.store.redis.RedisStores;
import com.github.fppt.jedismock.RedisServer;
import org.h2.tools.RunScript;
import redis.clients.jedis.Jedis;

import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.util.UUID;

import java.time.LocalDate;

import static com.joyread.TestRunner.assertEquals;
import static com.joyread.TestRunner.assertTrue;

/**
 * Redis 型存储契约测试（P3）：用 jedis-mock（纯 Java 进程内 Redis）验证
 * 令牌黑名单 / 登录失败锁定 / 同步幂等 / AI 配额 Lua / 每日新卡计数的 Key 与 TTL 语义。
 *
 * <p>注意：jedis-mock 支持 EVAL 与 ZSET，因此 Lua 配额脚本可在此验证；
 * 但 mock 的过期清理是惰性的，TTL 到期后的真实行为仍需真 Redis 冒烟。</p>
 */
public final class RedisContractSuite {

    private static RedisServer startRedis() {
        try {
            return RedisServer.newRedisServer().start();
        } catch (Exception e) {
            throw new IllegalStateException("无法启动进程内 Redis: " + e.getMessage(), e);
        }
    }

    private static void stop(RedisServer server) {
        try {
            server.stop();
        } catch (Exception ignored) {
            // 测试收尾忽略
        }
    }

    private static void initSchema(Db db) {
        try (Connection conn = db.borrow();
             Reader reader = new InputStreamReader(RedisContractSuite.class.getResourceAsStream("/h2-schema.sql"),
                     StandardCharsets.UTF_8)) {
            RunScript.execute(conn, reader);
        } catch (Exception e) {
            throw new IllegalStateException("H2 schema 初始化失败: " + e.getMessage(), e);
        }
    }

    private static RedisStores connect(RedisServer server) {
        JoyReadConfig cfg = JoyReadConfig.jdbc("jdbc:h2:mem:unused;MODE=MySQL", "sa", "")
                .withRedis(server.getHost(), server.getBindPort(), "");
        return RedisStores.connect(cfg);
    }

    public static void main(String[] args) {
        TestRunner r = new TestRunner();
        System.out.println("\n================ [6] Redis 契约测试 · jedis-mock ================");

        r.run("REDIS-TOKEN", "RR-01", "JWT 黑名单按 jti 写入并带 TTL，未吊销令牌不受影响", () -> {
            RedisServer server = startRedis();
            try (RedisStores redis = connect(server)) {
                var blacklist = redis.tokenBlacklist();
                assertTrue(!blacklist.isRevoked("jti-a"), "初始不应命中黑名单");
                blacklist.revoke("jti-a", 60_000L);
                assertTrue(blacklist.isRevoked("jti-a"), "吊销后应命中");
                assertTrue(!blacklist.isRevoked("jti-b"), "其他 jti 不应受影响");
                try (Jedis jedis = new Jedis(server.getHost(), server.getBindPort())) {
                    long pttl = jedis.pttl("jr:jwt:bl:jti-a");
                    assertTrue(pttl > 0 && pttl <= 60_000L, "TTL 应落在剩余有效期窗口内: " + pttl);
                }
            } finally {
                stop(server);
            }
        });

        r.run("REDIS-LOGIN", "RR-02", "登录失败计数 INCR + 15 分钟窗口，锁定与重置生效", () -> {
            RedisServer server = startRedis();
            try (RedisStores redis = connect(server)) {
                var attempts = redis.loginAttempts();
                for (int i = 1; i <= 5; i++) {
                    assertEquals(i, attempts.incrementFailure("lock@joyread.app"), "第 " + i + " 次失败计数");
                }
                long until = System.currentTimeMillis() + 900_000L;
                attempts.lock("lock@joyread.app", until);
                assertTrue(attempts.lockedUntil("lock@joyread.app") > System.currentTimeMillis(), "锁定应生效");
                try (Jedis jedis = new Jedis(server.getHost(), server.getBindPort())) {
                    long pttl = jedis.pttl("jr:login:fail:lock@joyread.app");
                    assertTrue(pttl > 0 && pttl <= 900_000L, "失败计数应带 15 分钟 TTL: " + pttl);
                }
                attempts.reset("lock@joyread.app");
                assertEquals(0L, attempts.lockedUntil("lock@joyread.app"), "重置后应解除锁定");
            } finally {
                stop(server);
            }
        });

        r.run("REDIS-IDEM", "RR-03", "同步幂等缓存 JSON 往返、按用户隔离与 TTL", () -> {
            RedisServer server = startRedis();
            try (RedisStores redis = connect(server)) {
                var store = redis.idempotency();
                java.util.Map<String, Object> body = new java.util.LinkedHashMap<>();
                body.put("newCursor", 7L);
                body.put("conflicts", java.util.List.of(java.util.Map.of("uuid", "u1")));
                store.put(101L, "req-1", body, 600_000L);
                var hit = store.find(101L, "req-1").orElseThrow();
                assertEquals(7, ((Number) hit.get("newCursor")).intValue(), "游标应还原");
                assertTrue(hit.get("conflicts") instanceof java.util.List<?> l && l.size() == 1, "嵌套结构应还原");
                assertTrue(store.find(102L, "req-1").isEmpty(), "不同用户不应共享幂等缓存");
                assertTrue(store.find(101L, "req-404").isEmpty(), "未写入的请求应返回空");
                try (Jedis jedis = new Jedis(server.getHost(), server.getBindPort())) {
                    long pttl = jedis.pttl("jr:idem:101:req-1");
                    assertTrue(pttl > 0 && pttl <= 600_000L, "幂等缓存应带 TTL: " + pttl);
                }
            } finally {
                stop(server);
            }
        });

        r.run("REDIS-QUOTA", "RR-04", "AI 配额 Lua 原子扣减、每日耗尽、精确回滚与分钟限流", () -> {
            RedisServer server = startRedis();
            try (RedisStores redis = connect(server)) {
                var quota = redis.quota();

                // 每日配额 2：两次成功，第三次耗尽
                QuotaStore.QuotaLease first = quota.tryAcquire(201L, 2, 5);
                assertEquals(1, first.remaining(), "首次扣减后剩余 1");
                QuotaStore.QuotaLease second = quota.tryAcquire(201L, 2, 5);
                assertEquals(0, second.remaining(), "第二次扣减后剩余 0");
                try {
                    quota.tryAcquire(201L, 2, 5);
                    throw new AssertionError("每日配额耗尽应抛异常");
                } catch (BizException ex) {
                    assertEquals(40305, ex.getErrorCode().getCode(), "应返回 AI 配额错误码");
                }

                // 回滚第二次占用：每日计数回到 1，窗口成员被移除
                quota.rollback(201L, second);
                assertEquals(1, quota.remaining(201L, 2), "回滚后应恢复 1 次额度");
                try (Jedis jedis = new Jedis(server.getHost(), server.getBindPort())) {
                    assertEquals(1L, jedis.zcard("jr:ai:win:201"), "窗口 ZSET 应只剩 1 个成员");
                    assertEquals("1", jedis.get("jr:ai:day:201:" + LocalDate.now()), "每日计数应为 1");
                }

                // 分钟限流：maxPerMinute=2
                quota.tryAcquire(202L, 10, 2);
                quota.tryAcquire(202L, 10, 2);
                try {
                    quota.tryAcquire(202L, 10, 2);
                    throw new AssertionError("超过分钟窗口应被限流");
                } catch (BizException ex) {
                    assertEquals(40305, ex.getErrorCode().getCode(), "限流同用 AI 配额错误码");
                    assertTrue(ex.getMessage().contains("过于频繁"), "应为分钟限流文案: " + ex.getMessage());
                }
            } finally {
                stop(server);
            }
        });

        r.run("REDIS-DAILYNEW", "RR-05", "每日新卡计数 INCR 与 1 天 TTL", () -> {
            RedisServer server = startRedis();
            try (RedisStores redis = connect(server)) {
                var counter = redis.dailyNewCards();
                LocalDate today = LocalDate.now();
                assertEquals(0, counter.get(301L, today), "初始计数为 0");
                assertEquals(1, counter.increment(301L, today), "首次为 1");
                assertEquals(2, counter.increment(301L, today), "再次为 2");
                try (Jedis jedis = new Jedis(server.getHost(), server.getBindPort())) {
                    long ttl = jedis.ttl("jr:review:new:301:" + today);
                    assertTrue(ttl > 80_000 && ttl <= 86_400, "应带 1 天 TTL: " + ttl);
                }
            } finally {
                stop(server);
            }
        });

        r.run("REDIS-STACK", "RR-06", "服务层跑通 MySQL(H2)+Redis：JWT 吊销、AI 分钟限流、每日新卡计数", () -> {
            RedisServer server = startRedis();
            Db db = new Db("jdbc:h2:mem:rr_" + UUID.randomUUID().toString().replace("-", "")
                    + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1",
                    "sa", "");
            RedisStores redis = connect(server);
            Repositories repo = null;
            try {
                initSchema(db);
                repo = JdbcStores.assemble(db, redis);
                assertEquals("jdbc+redis", repo.backend(), "装配应为 MySQL + Redis");
                JoyReadContext ctx = new JoyReadContext(repo);
                var session = ctx.authService.register("redis@joyread.app", "Pass2026", "缓存书友", "web-r", "WEB", "Chrome");
                long uid = ((Number) ((java.util.Map<?, ?>) session.get("user")).get("id")).longValue();
                String token = String.valueOf(session.get("accessToken"));
                ctx.jwtProvider.verify(token, "ACCESS");

                // 1) 设备踢出：令牌进入 Redis 黑名单后立即失效
                long deviceRecordId = ((Number) ctx.authService.listDevices(uid).get(0).get("id")).longValue();
                ctx.authService.revokeDevice(uid, deviceRecordId);
                boolean revoked = false;
                try {
                    ctx.jwtProvider.verify(token, "ACCESS");
                } catch (BizException ex) {
                    revoked = ex.getErrorCode().getCode() == 40102;
                }
                assertTrue(revoked, "被踢设备的 AccessToken 应因 Redis 黑名单立即失效");
                try (Jedis jedis = new Jedis(server.getHost(), server.getBindPort())) {
                    assertTrue(jedis.keys("jr:jwt:bl:*").size() >= 1, "黑名单 Key 应写入 Redis");
                }

                // 2) AI 分钟限流：默认 5 次/分钟，第 6 次应被 Redis 原子脚本拦截
                for (int i = 0; i < 5; i++) {
                    ctx.aiCompanionService.streamChat(uid, 1002L, 2, "QA", "", "第 " + i + " 次提问", false);
                }
                boolean rateLimited = false;
                try {
                    ctx.aiCompanionService.streamChat(uid, 1002L, 2, "QA", "", "第 6 次提问", false);
                } catch (BizException ex) {
                    rateLimited = ex.getErrorCode().getCode() == 40305 && ex.getMessage().contains("过于频繁");
                }
                assertTrue(rateLimited, "第 6 次提问应被分钟窗口限流");

                // 3) 每日新卡计数：提交一张新卡后 Redis 计数应为 1
                var due = ctx.reviewService.getTodayDueQueue(uid, java.time.LocalDate.now());
                ctx.reviewService.submitReview(uid, String.valueOf(due.get(0).get("uuid")), 4, 2000,
                        java.time.LocalDate.now());
                try (Jedis jedis = new Jedis(server.getHost(), server.getBindPort())) {
                    assertEquals("1", jedis.get("jr:review:new:" + uid + ":" + java.time.LocalDate.now()),
                            "每日新卡计数应写入 Redis");
                }
            } finally {
                if (repo != null) {
                    repo.close();
                } else {
                    db.close();
                    redis.close();
                }
                stop(server);
            }
        });

        System.exit(r.summaryAndExitCode());
    }
}
