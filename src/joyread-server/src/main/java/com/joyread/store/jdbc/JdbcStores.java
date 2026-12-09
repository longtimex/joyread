package com.joyread.store.jdbc;

import com.joyread.store.JoyReadConfig;
import com.joyread.store.Repositories;
import com.joyread.store.ObjectStorage;
import com.joyread.store.memory.MemoryStores;
import com.joyread.store.minio.MinioObjectStorage;
import com.joyread.store.redis.RedisStores;

/**
 * 生产装配：MySQL 承载业务数据，Redis 承载限流/黑名单/幂等/每日新卡计数。
 *
 * <p>Redis 不可用时：生产环境直接终止启动（避免多实例失去限流与令牌吊销语义）；
 * 开发/测试环境打印告警并临时回退内存实现，保证本地无需 Redis 也能跑通。</p>
 */
public final class JdbcStores {

    private JdbcStores() {
    }

    public static Repositories create(JoyReadConfig config) {
        Db db = new Db(config.dbUrl(), config.dbUser(), config.dbPassword());
        System.out.println("[joyread] 存储后端：JDBC（MySQL），连接池已就绪");

        RedisStores redis = null;
        try {
            redis = RedisStores.connect(config);
            System.out.println("[joyread] 缓存后端：Redis（" + config.redisHost() + ":" + config.redisPort() + "）");
        } catch (RuntimeException e) {
            if ("prod".equalsIgnoreCase(config.profile())) {
                db.close();
                throw e;
            }
            System.out.println("[joyread] 警告：Redis 不可用，已临时回退进程内实现（限流/黑名单/幂等将不跨实例）: "
                    + e.getMessage());
        }
        ObjectStorage objects;
        try {
            objects = MinioObjectStorage.connect(config);
        } catch (RuntimeException e) {
            if ("prod".equalsIgnoreCase(config.profile())) {
                db.close();
                if (redis != null) {
                    redis.close();
                }
                throw e;
            }
            System.out.println("[joyread] 警告：MinIO 不可用，书籍原文件临时存于进程内（重启丢失）: " + e.getMessage());
            objects = MemoryStores.objectStorage();
        }
        return assemble(db, redis, objects);
    }

    /** 兼容旧调用：仅 MySQL，Redis 相关走内存（用于 H2 契约测试）。 */
    public static Repositories assemble(Db db) {
        return assemble(db, null);
    }

    /** 供测试注入已初始化的 H2 / Redis 替身。 */
    public static Repositories assemble(Db db, RedisStores redis) {
        return assemble(db, redis, MemoryStores.objectStorage());
    }

    public static Repositories assemble(Db db, RedisStores redis, ObjectStorage objects) {
        AutoCloseable resource = redis == null
                ? db
                : () -> {
                    try {
                        db.close();
                    } finally {
                        redis.close();
                    }
                };
        return new Repositories(
                JdbcAuthRepositories.users(db),
                JdbcAuthRepositories.devices(db),
                JdbcBookRepositories.books(db),
                JdbcBookRepositories.chapters(db),
                JdbcBookRepositories.shelves(db),
                JdbcSyncRepositories.progress(db),
                JdbcSyncRepositories.annotations(db),
                JdbcSyncRepositories.bookmarks(db),
                JdbcSyncRepositories.syncCursor(db),
                JdbcLearningRepositories.reviewCards(db),
                JdbcLearningRepositories.reviewLogs(db),
                redis == null ? MemoryStores.dailyNewCounter() : redis.dailyNewCards(),
                JdbcLearningRepositories.clubs(db),
                JdbcLearningRepositories.clubPosts(db),
                JdbcLearningRepositories.dailyStats(db),
                JdbcLearningRepositories.badges(db),
                JdbcMiscRepositories.aiSessions(db),
                JdbcMiscRepositories.auditLogs(db),
                redis == null ? MemoryStores.tokenBlacklist() : redis.tokenBlacklist(),
                redis == null ? MemoryStores.loginAttemptStore() : redis.loginAttempts(),
                redis == null ? MemoryStores.idempotencyStore() : redis.idempotency(),
                redis == null ? MemoryStores.quotaStore() : redis.quota(),
                objects,
                db::inTx,
                resource,
                redis == null ? "jdbc" : "jdbc+redis");
    }
}
