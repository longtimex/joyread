package com.joyread.store;

import com.joyread.store.jdbc.JdbcStores;
import com.joyread.store.memory.MemoryStores;

/**
 * 仓储装配点：把各聚合仓储打包成一个依赖，供 {@code JoyReadContext} 按环境装配。
 *
 * <p>装配规则（对齐《持久化改造方案》第 2 节）：</p>
 * <ul>
 *   <li>{@code JOYREAD_STORAGE=memory}（默认）：{@link MemoryStores} 内存实现，开发与自动化测试零外部依赖</li>
 *   <li>{@code JOYREAD_STORAGE=jdbc}：MySQL 落库 + Redis 限流/黑名单/幂等（{@link JdbcStores}）；Redis 不可用时按环境回退或终止</li>
 * </ul>
 */
public final class Repositories implements AutoCloseable {

    public final UserRepository users;
    public final DeviceRepository devices;
    public final BookRepository books;
    public final ChapterRepository chapters;
    public final ShelfRepository shelves;
    public final ProgressRepository progress;
    public final AnnotationRepository annotations;
    public final BookmarkRepository bookmarks;
    public final SyncCursorRepository syncCursor;
    public final ReviewCardRepository reviewCards;
    public final ReviewLogRepository reviewLogs;
    public final DailyNewCounterRepository dailyNewCards;
    public final ClubRepository clubs;
    public final ClubPostRepository clubPosts;
    public final DailyStatRepository dailyStats;
    public final BadgeRepository badges;
    public final AiSessionRepository aiSessions;
    public final AuditLogRepository auditLogs;
    public final TokenBlacklist tokenBlacklist;
    public final LoginAttemptStore loginAttempts;
    public final IdempotencyStore idempotency;
    public final QuotaStore quota;

    public final ObjectStorage objects;
    public final Transactions transactions;
    private final AutoCloseable resource;
    private final String backend;

    public Repositories(UserRepository users,
                        DeviceRepository devices,
                        BookRepository books,
                        ChapterRepository chapters,
                        ShelfRepository shelves,
                        ProgressRepository progress,
                        AnnotationRepository annotations,
                        BookmarkRepository bookmarks,
                        SyncCursorRepository syncCursor,
                        ReviewCardRepository reviewCards,
                        ReviewLogRepository reviewLogs,
                        DailyNewCounterRepository dailyNewCards,
                        ClubRepository clubs,
                        ClubPostRepository clubPosts,
                        DailyStatRepository dailyStats,
                        BadgeRepository badges,
                        AiSessionRepository aiSessions,
                        AuditLogRepository auditLogs,
                        TokenBlacklist tokenBlacklist,
                        LoginAttemptStore loginAttempts,
                        IdempotencyStore idempotency,
                        QuotaStore quota) {
        this(users, devices, books, chapters, shelves, progress, annotations, bookmarks, syncCursor,
                reviewCards, reviewLogs, dailyNewCards, clubs, clubPosts, dailyStats, badges,
                aiSessions, auditLogs, tokenBlacklist, loginAttempts, idempotency, quota,
                MemoryStores.objectStorage(), Transactions.NONE, null, "memory");
    }

    public Repositories(UserRepository users,
                        DeviceRepository devices,
                        BookRepository books,
                        ChapterRepository chapters,
                        ShelfRepository shelves,
                        ProgressRepository progress,
                        AnnotationRepository annotations,
                        BookmarkRepository bookmarks,
                        SyncCursorRepository syncCursor,
                        ReviewCardRepository reviewCards,
                        ReviewLogRepository reviewLogs,
                        DailyNewCounterRepository dailyNewCards,
                        ClubRepository clubs,
                        ClubPostRepository clubPosts,
                        DailyStatRepository dailyStats,
                        BadgeRepository badges,
                        AiSessionRepository aiSessions,
                        AuditLogRepository auditLogs,
                        TokenBlacklist tokenBlacklist,
                        LoginAttemptStore loginAttempts,
                        IdempotencyStore idempotency,
                        QuotaStore quota,
                        ObjectStorage objects,
                        Transactions transactions,
                        AutoCloseable resource,
                        String backend) {
        this.users = users;
        this.devices = devices;
        this.books = books;
        this.chapters = chapters;
        this.shelves = shelves;
        this.progress = progress;
        this.annotations = annotations;
        this.bookmarks = bookmarks;
        this.syncCursor = syncCursor;
        this.reviewCards = reviewCards;
        this.reviewLogs = reviewLogs;
        this.dailyNewCards = dailyNewCards;
        this.clubs = clubs;
        this.clubPosts = clubPosts;
        this.dailyStats = dailyStats;
        this.badges = badges;
        this.aiSessions = aiSessions;
        this.auditLogs = auditLogs;
        this.tokenBlacklist = tokenBlacklist;
        this.loginAttempts = loginAttempts;
        this.idempotency = idempotency;
        this.quota = quota;
        this.objects = objects;
        this.transactions = transactions;
        this.resource = resource;
        this.backend = backend;
    }

    public static Repositories create(JoyReadConfig config) {
        if (config.isJdbc()) {
            return JdbcStores.create(config);
        }
        // 生产环境保护：prod 下必须显式切到 jdbc，避免容器重启丢数据
        config.assertNotMemoryInProduction();
        return MemoryStores.create();
    }

    public static Repositories inMemory() {
        return MemoryStores.create();
    }

    public String backend() {
        return backend;
    }

    @Override
    public void close() {
        if (resource != null) {
            try {
                resource.close();
            } catch (Exception ignored) {
                // 关闭连接池失败无需影响退出流程
            }
        }
    }
}
