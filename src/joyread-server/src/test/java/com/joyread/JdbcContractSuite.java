package com.joyread;

import com.joyread.common.PasswordHasher;
import com.joyread.module.auth.User;
import com.joyread.module.book.Book;
import com.joyread.module.book.BookChapter;
import com.joyread.module.reader.Annotation;
import com.joyread.module.reader.ReadingProgress;
import com.joyread.common.JsonUtil;
import com.joyread.server.JoyReadContext;
import com.joyread.store.DailyStat;
import com.joyread.store.Repositories;
import com.joyread.store.jdbc.Db;
import com.joyread.store.jdbc.JdbcStores;
import org.h2.tools.RunScript;

import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static com.joyread.TestRunner.assertEquals;
import static com.joyread.TestRunner.assertTrue;

/**
 * JDBC 仓储契约测试：用 H2（MODE=MySQL）跑与内存实现完全相同的 RC-01~RC-12，
 * 再追加 RC-13「进程重启后数据仍在」。
 *
 * <p>不依赖 Docker：H2 内存库 + {@code DB_CLOSE_DELAY=-1} 模拟同一实例重启后重连。
 * 真实 MySQL 的差异（JSON 列、FULLTEXT、时区）仍需在部署环境跑一次集成测试。</p>
 */
public final class JdbcContractSuite {

    private static final String SCHEMA = "/h2-schema.sql";

    public static void main(String[] args) {
        TestRunner r = new TestRunner();
        System.out.println("\n================ [5] 仓储契约测试 · JDBC/H2 ================");
        RepositoryContractCases.register(r, JdbcContractSuite::freshRepositories);
        registerRestartCase(r);
        registerServiceStackCase(r);
        registerSyncTxCase(r);
        registerLimitCase(r);
        registerBootTwiceCase(r);
        registerObjectStorageCase(r);
        System.exit(r.summaryAndExitCode());
    }

    /** 每个用例一个独立内存库，避免用例之间互相污染。 */
    private static Repositories freshRepositories() {
        return openDb("jdbc:h2:mem:jr_" + UUID.randomUUID().toString().replace("-", "")
                + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1");
    }

    private static Repositories openDb(String url) {
        Db db = new Db(url, "sa", "");
        try (Connection conn = db.borrow(); Reader reader = new InputStreamReader(
                JdbcContractSuite.class.getResourceAsStream(SCHEMA), StandardCharsets.UTF_8)) {
            RunScript.execute(conn, reader);
        } catch (Exception e) {
            throw new IllegalStateException("H2 schema 初始化失败: " + e.getMessage(), e);
        }
        return JdbcStores.assemble(db);
    }

    /**
     * 服务层在 JDBC 后端下的端到端闭环：注册 → 冷启动赠书 → 剪藏解析入库 → 同步推送/拉取
     * → 书签 → 复习 → 阅读心跳看板 → AI SSE。用于确认「接口 + 仓储」组合在真实 SQL 上可用。
     */
    private static void registerServiceStackCase(TestRunner r) {
        r.run("CONTRACT-STACK", "RC-14", "服务层跑通 JDBC 后端：注册/赠书/剪藏/同步/书签/复习/看板/AI", () -> {
            Repositories repo = freshRepositories();
            try {
                JoyReadContext ctx = new JoyReadContext(repo);
                var session = ctx.authService.register("jdbc@joyread.app", "Pass2026", "JDBC 书友", "web-9", "WEB", "Chrome");
                long uid = ((Number) ((java.util.Map<?, ?>) session.get("user")).get("id")).longValue();
                assertEquals(2, ctx.bookService.listBookshelf(uid, false).size(), "冷启动应赠入 2 本公版书");
                assertEquals(2, ctx.reviewService.getTodayDueQueue(uid, java.time.LocalDate.now()).size(),
                        "冷启动应预置 2 张闪卡");

                var clipped = ctx.bookService.clipWebArticle(uid, "https://example.com/jdbc-post",
                        "<article><p>第一段：持久化改造。</p><p>第二段：契约测试。</p></article>");
                assertTrue(clipped.getTotalChapters() >= 1, "剪藏应解析出章节");
                assertEquals(1, ctx.bookService.getChapters(uid, clipped.getId()).size(), "剪藏正文应可读取");

                var push = ctx.syncEngine.push(uid, java.util.Map.of(
                        "clientRequestId", "req-jdbc-1",
                        "deviceId", "web-9",
                        "progressUpdates", java.util.List.of(java.util.Map.of(
                                "bookId", 1002L, "locator", "epubcfi(/6/8[ch04]!/4/2/1:0)",
                                "progressPercent", 42.0, "currentChapterIndex", 4,
                                "devicePlatform", "WEB", "clientUpdatedAt", System.currentTimeMillis())),
                        "annotationChanges", java.util.List.of(java.util.Map.of(
                                "uuid", "anno-jdbc-1", "bookId", 1002L, "type", "HIGHLIGHT",
                                "chapterIndex", 4, "locatorRange", "epubcfi(/6/8,/1:0,/1:12)",
                                "quoteText", "模块化边界", "noteContent", "落库笔记",
                                "color", "YELLOW", "clientUpdatedAt", System.currentTimeMillis()))));
                assertTrue(((Number) push.get("newCursor")).longValue() > 0, "推送应推进同步游标");

                var pull = ctx.syncEngine.pull(uid, 0L);
                assertEquals(1, ((java.util.List<?>) pull.get("progressUpdates")).size(), "Pull 应返回 1 条进度");
                assertEquals(1, ((java.util.List<?>) pull.get("annotations")).size(), "Pull 应返回 1 条批注");

                var bm = ctx.syncEngine.addBookmark(uid, 1002L, 4, "epubcfi(/6/8[ch04]!/4/2/1:20)", "关键页");
                assertEquals(1, ctx.syncEngine.listBookmarks(uid, 1002L).size(), "书签应落库并列出");
                assertTrue(ctx.syncEngine.removeBookmark(uid, 1002L, ((Number) bm.get("id")).longValue()),
                        "书签应可删除");

                var due = ctx.reviewService.getTodayDueQueue(uid, java.time.LocalDate.now());
                var cardUuid = String.valueOf(due.get(0).get("uuid"));
                ctx.reviewService.submitReview(uid, cardUuid, 4, 3200, java.time.LocalDate.now());
                assertEquals(1.0, ctx.reviewService.getRetentionRate(uid) > 0 ? 1.0 : 0.0, "复习流水应可统计");

                var hb = ctx.clubAndStatsService.recordReadingHeartbeat(uid, 120, 600, java.time.LocalDate.now());
                assertEquals(120, ((Number) hb.get("todayDurationSeconds")).intValue(), "心跳时长应落库");
                var dash = ctx.clubAndStatsService.getDashboard(uid, java.time.LocalDate.now());
                assertTrue(((Number) dash.get("totalDurationSeconds")).intValue() >= 120, "看板应汇总今日时长");

                var frames = ctx.aiCompanionService.streamChat(uid, 1002L, 4, "QA", "模块化边界", "本章讲了什么", false);
                assertTrue(!frames.isEmpty(), "AI 伴读应输出 SSE 帧");
                assertTrue(ctx.aiCompanionService.getTotalSessions() >= 1, "AI 会话应落库");
                assertTrue(ctx.adminService.getAuditLogs("ADMIN").isEmpty(), "初始审计日志应为空且接口可用");

                // 校验 JSON 列确实写入了合法 JSON（tags / conflict backups）
                var anno = ctx.syncEngine.getAnnotation("anno-jdbc-1");
                assertTrue(anno != null && JsonUtil.stringify(anno.toMap()).contains("落库笔记"), "批注应按 UUID 落库");
            } finally {
                repo.close();
            }
        });
    }

    /**
     * P4：同步推送事务化验证。
     * 1) 一批进度+批注共 3 条变更 → 游标 = 3、变更日志 3 行、版本连续；
     * 2) 相同 clientRequestId 重放 → 命中幂等，游标与日志不增长；
     * 3) 批内第二条写库失败 → 整批回滚，进度不被半更新、游标与日志不变；
     * 4) 4 线程 × 5 次并发 push → 游标与日志严格等于 23，版本无重复无丢失。
     */
    private static void registerSyncTxCase(TestRunner r) {
        r.run("CONTRACT-SYNC-TX", "RC-15", "P4：push 事务化 + 游标行锁 + 变更日志（回滚/幂等/并发）", () -> {
            Repositories repo = freshRepositories();
            try {
                JoyReadContext ctx = new JoyReadContext(repo);
                var session = ctx.authService.register("tx@joyread.app", "Pass2026", "事务书友", "web-tx", "WEB", "Chrome");
                long uid = ((Number) ((java.util.Map<?, ?>) session.get("user")).get("id")).longValue();
                assertEquals(0L, repo.syncCursor.current(uid), "初始游标应为 0");

                long now = System.currentTimeMillis();
                var first = ctx.syncEngine.push(uid, java.util.Map.of(
                        "clientRequestId", "tx-req-1",
                        "deviceId", "web-tx",
                        "progressUpdates", java.util.List.of(
                                java.util.Map.of("bookId", 1001L, "locator", "epubcfi(/6/4[ch01]!/4/2/1:0)",
                                        "progressPercent", 10.0, "currentChapterIndex", 1,
                                        "devicePlatform", "WEB", "clientUpdatedAt", now),
                                java.util.Map.of("bookId", 1002L, "locator", "epubcfi(/6/4[ch01]!/4/2/1:0)",
                                        "progressPercent", 42.0, "currentChapterIndex", 1,
                                        "devicePlatform", "WEB", "clientUpdatedAt", now)),
                        "annotationChanges", java.util.List.of(java.util.Map.of(
                                "uuid", "tx-anno-1", "bookId", 1002L, "type", "HIGHLIGHT", "chapterIndex", 1,
                                "locatorRange", "epubcfi(/6/4,/1:0,/1:10)", "quoteText", "边界", "noteContent", "事务笔记",
                                "color", "YELLOW", "clientUpdatedAt", now))));
                assertEquals(3L, ((Number) first.get("newCursor")).longValue(), "3 条变更应推进 3 个版本");

                var changes = repo.syncCursor.listChanges(uid);
                assertEquals(3, changes.size(), "变更日志应写 3 行");
                assertEquals("PROGRESS", changes.get(0).get("entityType"), "第 1 行应为进度");
                assertEquals("ANNOTATION", changes.get(2).get("entityType"), "第 3 行应为批注");
                assertEquals(3L, repo.syncCursor.current(uid), "游标应回写为 3");

                var replay = ctx.syncEngine.push(uid, java.util.Map.of(
                        "clientRequestId", "tx-req-1", "deviceId", "web-tx",
                        "progressUpdates", java.util.List.of(java.util.Map.of("bookId", 1001L,
                                "locator", "txt:c=2:o=0", "progressPercent", 99.0, "currentChapterIndex", 2,
                                "devicePlatform", "WEB", "clientUpdatedAt", now))));
                assertEquals(3L, ((Number) replay.get("newCursor")).longValue(), "幂等重放应返回同游标");
                assertEquals(3, repo.syncCursor.countChanges(uid), "幂等重放不应新增变更日志");
                assertEquals(10.0, repo.progress.find(uid, 1001L).orElseThrow().getProgressPercent(),
                        "幂等重放不应改动进度");

                // 批内第二条写库失败（locator_range 超 512 列宽）→ 整批回滚
                boolean rolledBack = false;
                try {
                    ctx.syncEngine.push(uid, java.util.Map.of(
                            "clientRequestId", "tx-req-fail", "deviceId", "web-tx",
                            "progressUpdates", java.util.List.of(java.util.Map.of("bookId", 1002L,
                                    "locator", "epubcfi(/6/6[ch02]!/4/2/1:0)", "progressPercent", 60.0,
                                    "currentChapterIndex", 2, "devicePlatform", "ANDROID",
                                    "clientUpdatedAt", now + 1000)),
                            "annotationChanges", java.util.List.of(java.util.Map.of(
                                    "uuid", "tx-anno-bad", "bookId", 1002L, "type", "HIGHLIGHT", "chapterIndex", 2,
                                    "locatorRange", "e".repeat(600), "quoteText", "超长", "noteContent", "应回滚",
                                    "color", "YELLOW", "clientUpdatedAt", now + 1000))));
                } catch (RuntimeException ex) {
                    rolledBack = true;
                }
                assertTrue(rolledBack, "超长字段应触发写库失败并抛出异常");
                assertEquals(42.0, repo.progress.find(uid, 1002L).orElseThrow().getProgressPercent(),
                        "失败批次必须整体回滚，进度不能被半更新");
                assertEquals(3L, repo.syncCursor.current(uid), "失败批次不得推进游标");
                assertEquals(3, repo.syncCursor.countChanges(uid), "失败批次不得留下变更日志");

                // 并发 push：4 线程 × 5 次
                java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(4);
                java.util.concurrent.atomic.AtomicReference<Throwable> failure = new java.util.concurrent.atomic.AtomicReference<>();
                java.util.List<java.util.concurrent.Future<?>> futures = new java.util.ArrayList<>();
                for (int t = 0; t < 4; t++) {
                    final int tid = t;
                    futures.add(pool.submit(() -> {
                        for (int i = 0; i < 5; i++) {
                            try {
                                ctx.syncEngine.push(uid, java.util.Map.of(
                                        "clientRequestId", "cc-" + tid + "-" + i,
                                        "deviceId", "dev-" + tid,
                                        "progressUpdates", java.util.List.of(java.util.Map.of(
                                                "bookId", 9000L + tid * 10 + i,
                                                "locator", "txt:c=1:o=0",
                                                "progressPercent", (double) (i + 1),
                                                "currentChapterIndex", 1,
                                                "devicePlatform", "ANDROID",
                                                "clientUpdatedAt", System.currentTimeMillis()))));
                            } catch (Throwable e) {
                                failure.compareAndSet(null, e);
                            }
                        }
                    }));
                }
                for (var f : futures) {
                    try {
                        f.get();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("并发用例被中断", e);
                    } catch (java.util.concurrent.ExecutionException e) {
                        throw new IllegalStateException("并发用例执行失败", e.getCause());
                    }
                }
                pool.shutdown();
                assertTrue(failure.get() == null, "并发 push 不应抛异常: " + failure.get());
                assertEquals(23L, repo.syncCursor.current(uid), "20 次并发变更后游标应为 23");
                assertEquals(23, repo.syncCursor.countChanges(uid), "并发下变更日志应为 23 行且无丢失");
            } finally {
                repo.close();
            }
        });
    }

    /**
     * 收尾项：服务层主键自增 + 设备上限行锁 + 共读入组原子校验，全部跑在 JDBC 后端。
     */
    private static void registerLimitCase(TestRunner r) {
        r.run("CONTRACT-LIMITS", "RC-17", "自增主键、5 台设备上限淘汰与入组原子校验（JDBC）", () -> {
            Repositories repo = freshRepositories();
            try {
                JoyReadContext ctx = new JoyReadContext(repo);
                var session = ctx.authService.register("limit@joyread.app", "Pass2026", "上限书友", "dev-0", "WEB", "Chrome");
                long uid = ((Number) ((java.util.Map<?, ?>) session.get("user")).get("id")).longValue();
                assertTrue(uid > 0, "注册后应回填自增 ID: " + uid);

                // 再登录 5 台设备（合计 6 台），活跃设备应被淘汰到 5 台以内
                for (int i = 1; i <= 5; i++) {
                    ctx.authService.login("limit@joyread.app", "Pass2026", "dev-" + i, "ANDROID", "Pixel-" + i);
                }
                long active = repo.devices.listActiveByUser(uid).size();
                assertTrue(active <= 5, "活跃设备不得超过 5 台，实际=" + active);
                assertEquals(6, ctx.authService.listDevices(uid).size(), "被淘汰设备仍保留为已撤销记录");

                // 共读小组：自增 ID + 邀请码入组（事务内锁小组行）
                var club = ctx.clubAndStatsService.createClub(uid, 1002L, "上限验证共读", "", true);
                assertTrue(club.getId() > 0, "小组 ID 应回填");
                var session2 = ctx.authService.register("guest@joyread.app", "Pass2026", "访客", "g-1", "WEB", "Chrome");
                long guestId = ((Number) ((java.util.Map<?, ?>) session2.get("user")).get("id")).longValue();
                ctx.clubAndStatsService.joinClubByCode(guestId, club.getInviteCode());
                ctx.clubAndStatsService.joinClubByCode(guestId, club.getInviteCode());
                assertEquals(2, repo.clubs.countMembers(club.getId()), "重复入组应幂等，成员数应为 2");
            } finally {
                repo.close();
            }
        });
    }

    /**
     * 收尾项：同一数据库连续启动两次（预置公版书 / 演示账号会重复执行）必须幂等。
     */
    private static void registerBootTwiceCase(TestRunner r) {
        r.run("CONTRACT-BOOT", "RC-18", "JDBC 后端重复启动：公版书与演示账号预置幂等，新用户仍正常赠书", () -> {
            String url = "jdbc:h2:mem:jr_boot_" + UUID.randomUUID().toString().replace("-", "")
                    + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1";

            Repositories first = openDb(url);
            try {
                new JoyReadContext(first);
            } finally {
                first.close();
            }

            Repositories second = openDb(url);
            try {
                JoyReadContext ctx = new JoyReadContext(second);
                assertEquals(2L, second.books.findAll().stream()
                        .filter(b -> b.isPublicSample() && b.getParseStatus() == Book.ParseStatus.READY).count(),
                        "公版书应仍为 2 本，不因重复启动而 duplicate");
                var session = ctx.authService.register("boot@joyread.app", "Pass2026", "二次启动", "b-1", "WEB", "Chrome");
                long uid = ((Number) ((java.util.Map<?, ?>) session.get("user")).get("id")).longValue();
                assertEquals(2, ctx.bookService.listBookshelf(uid, false).size(), "新用户仍应获得 2 本公版试读书");
                assertEquals(2, ctx.reviewService.listAllUserCards(2L).size(),
                        "演示账号闪卡不应因重复启动而翻倍");
            } finally {
                second.close();
            }
        });
    }

    /**
     * P6：书籍原文件落对象存储，内容与 fileHash 一致，且可回读重解析。
     * 使用内存 ObjectStorage 验证装配与调用链；真实 MinIO 见 MinioObjectStorageSuite。
     */
    private static void registerObjectStorageCase(TestRunner r) {
        r.run("CONTRACT-OSS", "RC-19", "书籍原文件落对象存储、SHA-256 一致并可回读重解析", () -> {
            Repositories repo = freshRepositories();
            try {
                JoyReadContext ctx = new JoyReadContext(repo);
                var session = ctx.authService.register("oss@joyread.app", "Pass2026", "对象存储", "o-1", "WEB", "Chrome");
                long uid = ((Number) ((java.util.Map<?, ?>) session.get("user")).get("id")).longValue();

                Book clipped = ctx.bookService.clipWebArticle(uid, "https://example.com/oss-post",
                        "<article><p>第一段：对象存储。</p><p>第二段：原文件留档。</p></article>");
                assertTrue(clipped.getObjectKey() != null && !clipped.getObjectKey().isBlank(), "应生成对象 Key");
                assertTrue(repo.objects.exists(clipped.getObjectKey()), "原文件应写入对象存储");

                byte[] stored = repo.objects.get(clipped.getObjectKey());
                assertEquals(clipped.getFileHash(), com.joyread.common.PasswordHasher.sha256Hex(stored),
                        "对象内容 SHA-256 应与预上传声明一致");

                int chaptersBefore = ctx.bookService.getChapters(uid, clipped.getId()).size();
                Book reparsed = ctx.bookService.reparseFromStorage(uid, clipped.getId());
                assertEquals(chaptersBefore, reparsed.getTotalChapters(), "回读重解析后章节数应一致");
                assertEquals(Book.ParseStatus.READY, reparsed.getParseStatus(), "重解析后应为 READY");
            } finally {
                repo.close();
            }
        });
    }

    private static void registerRestartCase(TestRunner r) {
        r.run("CONTRACT-RESTART", "RC-13", "JDBC 实现：重连后用户/书籍/批注/进度/统计仍在（模拟进程重启）", () -> {
            String url = "jdbc:h2:mem:jr_restart_" + UUID.randomUUID().toString().replace("-", "")
                    + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1";

            Repositories first = openDb(url);
            try {
                User u = new User(301L, "restart@joyread.app", PasswordHasher.hashPassword("Pass2026"), "重启验证", "USER");
                assertTrue(first.users.insert(u), "重启前应成功注册");
                Book b = new Book(3001L, "重启之书", "作者", Book.BookFormat.EPUB, "d".repeat(64), 2048L, "u301/3001.epub", 301L);
                b.setParseStatus(Book.ParseStatus.READY);
                first.books.insert(b);
                first.chapters.replaceBookChapters(3001L, List.of(
                        new BookChapter(1L, 3001L, 1, "第一章", "epubcfi(/6/4[ch01]!/4/2/1:0)", "正文", null)));
                first.shelves.insert(new com.joyread.module.book.UserBookshelf(1L, 301L, 3001L, "默认书架"));
                first.annotations.upsert(new Annotation("anno-restart", 301L, 3001L, "HIGHLIGHT", 1,
                        "epubcfi(/6/4,/1:0,/1:8)", "金句", "重启前笔记", "YELLOW", 1L, 1_700_000_000_000L));
                first.progress.upsert(new ReadingProgress(301L, 3001L, "epubcfi(/6/4[ch01]!/4/2/1:0)",
                        12.5, 1, "ANDROID", 1L, 1_700_000_000_000L));
                DailyStat st = new DailyStat(301L, LocalDate.now());
                st.addDuration(900);
                st.setGoalAchieved(true);
                first.dailyStats.save(st);
                first.syncCursor.next(301L);
            } finally {
                first.close();
            }

            Repositories second = openDb(url);
            try {
                assertEquals("重启验证", second.users.findById(301L).orElseThrow().getNickname(), "用户应仍在");
                assertEquals(3001L, second.books.findByFileHash("d".repeat(64)).orElseThrow().getId(), "书籍应仍在");
                assertEquals(1, second.chapters.listByBook(3001L).size(), "章节应仍在");
                assertEquals(1, second.shelves.listByUser(301L, false).size(), "书架应仍在");
                assertEquals("重启前笔记", second.annotations.findByUuid("anno-restart").orElseThrow().getNoteContent(),
                        "批注应仍在");
                assertEquals(12.5, second.progress.find(301L, 3001L).orElseThrow().getProgressPercent(),
                        "阅读进度应仍在");
                assertEquals(900, second.dailyStats.find(301L, LocalDate.now()).orElseThrow().getDurationSeconds(),
                        "每日统计应仍在");
                assertEquals(1L, second.syncCursor.current(301L), "同步游标应仍在");
            } finally {
                second.close();
            }
        });
    }
}
