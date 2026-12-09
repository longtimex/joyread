package com.joyread;

import com.joyread.common.BizException;
import com.joyread.common.JsonUtil;
import com.joyread.module.book.Book;
import com.joyread.server.JoyReadContext;
import com.joyread.store.JoyReadConfig;
import com.joyread.store.Repositories;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.joyread.TestRunner.assertEquals;
import static com.joyread.TestRunner.assertTrue;

/**
 * 真实环境冒烟（MySQL + Redis + MinIO），由 GitHub Actions 以两个独立进程执行：
 *
 * <pre>
 *   java -cp ... com.joyread.PersistenceSmokeSuite phase1 target/smoke-state.txt
 *   java -cp ... com.joyread.PersistenceSmokeSuite phase2 target/smoke-state.txt
 * </pre>
 *
 * <p>phase1 写业务数据并落一个状态文件；phase2 是**新 JVM 进程**，只凭连接串重新装配，
 * 用来验证「进程重启后数据仍在」以及 Redis 黑名单/配额、MinIO 原文件跨进程可见。</p>
 *
 * <p>环境变量与生产一致：JOYREAD_STORAGE=jdbc、JOYREAD_DB_URL/USER/PASSWORD、
 * JOYREAD_REDIS_HOST/PORT（可选 PASSWORD）、JOYREAD_MINIO_ENDPOINT/USER/PASSWORD/BUCKET、
 * JOYREAD_JWT_SECRET（≥32 字符）、SPRING_PROFILES_ACTIVE=ci（非 prod，允许演示账号）。</p>
 */
public final class PersistenceSmokeSuite {

    private PersistenceSmokeSuite() {
    }

    public static void main(String[] args) {
        String phase = args.length > 0 ? args[0] : "phase1";
        Path stateFile = Path.of(args.length > 1 ? args[1] : "target/smoke-state.txt");

        TestRunner r = new TestRunner();
        System.out.println("\n================ [8] 真实环境冒烟 · " + phase + " ================");

        if ("phase1".equalsIgnoreCase(phase)) {
            try (Repositories repo = Repositories.create(JoyReadConfig.fromEnv())) {
                runPhase1(r, stateFile, repo);
            }
        } else if ("phase2".equalsIgnoreCase(phase)) {
            try (Repositories repo = Repositories.create(JoyReadConfig.fromEnv())) {
                runPhase2(r, stateFile, repo);
            }
        } else {
            System.err.println("未知阶段: " + phase + "（仅支持 phase1 / phase2）");
            System.exit(2);
        }
        System.exit(r.summaryAndExitCode());
    }

    static void runPhase1(TestRunner r, Path stateFile, Repositories repo) {
        r.run("SMOKE", "SM-01", "phase1：注册→赠书→剪藏→同步→书签→复习→心跳→AI→建圈，并写入状态文件", () -> {
            {
                assertEquals("jdbc+redis", repo.backend(), "冒烟必须跑在 MySQL + Redis 装配上");
                JoyReadContext ctx = new JoyReadContext(repo);

                String email = "smoke+" + System.currentTimeMillis() + "@joyread.app";
                var session = ctx.authService.register(email, "Pass2026", "冒烟用户", "smoke-a", "WEB", "Chrome");
                long uid = ((Number) ((Map<?, ?>) session.get("user")).get("id")).longValue();
                String tokenA = String.valueOf(session.get("accessToken"));
                assertTrue(uid > 0, "注册应回填自增 ID");
                assertEquals(2, ctx.bookService.listBookshelf(uid, false).size(), "冷启动应赠入 2 本公版书");

                // 第二台设备：保留 tokenB 给 phase2 验证「未吊销令牌跨进程仍有效」
                var sessionB = ctx.authService.login(email, "Pass2026", "smoke-b", "ANDROID", "Pixel");
                String tokenB = String.valueOf(sessionB.get("accessToken"));

                // 吊销 smoke-a 设备 → tokenA 进 Redis 黑名单（phase2 验证跨进程仍生效）
                long deviceRecordId = ctx.authService.listDevices(uid).stream()
                        .filter(d -> "smoke-a".equals(d.get("deviceId")))
                        .map(d -> ((Number) d.get("id")).longValue())
                        .findFirst()
                        .orElseThrow(() -> new IllegalStateException("找不到 smoke-a 设备记录"));
                ctx.authService.revokeDevice(uid, deviceRecordId);
                boolean revokedNow = false;
                try {
                    ctx.jwtProvider.verify(tokenA, "ACCESS");
                } catch (BizException ex) {
                    revokedNow = ex.getErrorCode().getCode() == 40102;
                }
                assertTrue(revokedNow, "吊销后 tokenA 应立即失效");
                ctx.jwtProvider.verify(tokenB, "ACCESS");

                long stamp = System.currentTimeMillis();
                Book book = ctx.bookService.clipWebArticle(uid, "https://example.com/smoke-" + stamp,
                        "<article><p>冒烟段落一：持久化。</p><p>冒烟段落二：对象存储。</p></article>");
                assertTrue(book.getId() > 0, "剪藏书籍应有主键");
                assertTrue(ctx.bookService.getChapters(uid, book.getId()).size() >= 1, "剪藏应解析出章节");
                assertTrue(repo.objects.exists(book.getObjectKey()), "原文件应写入 MinIO");

                String annoUuid = "smoke-anno-" + stamp;
                var push = ctx.syncEngine.push(uid, Map.of(
                        "clientRequestId", "smoke-req-" + stamp,
                        "deviceId", "smoke-b",
                        "progressUpdates", List.of(Map.of(
                                "bookId", book.getId(),
                                "locator", "epubcfi(/6/4[ch01]!/4/2/1:0)",
                                "progressPercent", 33.5,
                                "currentChapterIndex", 1,
                                "devicePlatform", "ANDROID",
                                "clientUpdatedAt", stamp)),
                        "annotationChanges", List.of(Map.of(
                                "uuid", annoUuid,
                                "bookId", book.getId(),
                                "type", "HIGHLIGHT",
                                "chapterIndex", 1,
                                "locatorRange", "epubcfi(/6/4,/1:0,/1:12)",
                                "quoteText", "冒烟段落一",
                                "noteContent", "跨进程验证笔记",
                                "color", "YELLOW",
                                "clientUpdatedAt", stamp))));
                assertTrue(((Number) push.get("newCursor")).longValue() >= 2, "同步游标应推进");

                var bookmark = ctx.syncEngine.addBookmark(uid, book.getId(), 1,
                        "epubcfi(/6/4[ch01]!/4/2/1:5)", "冒烟书签");
                long bookmarkId = ((Number) bookmark.get("id")).longValue();

                var due = ctx.reviewService.getTodayDueQueue(uid, LocalDate.now());
                String cardUuid = String.valueOf(due.get(0).get("uuid"));
                ctx.reviewService.submitReview(uid, cardUuid, 4, 2500, LocalDate.now());

                ctx.clubAndStatsService.recordReadingHeartbeat(uid, 120, 600, LocalDate.now());
                var frames = ctx.aiCompanionService.streamChat(uid, 1002L, 2, "QA", "", "冒烟提问", false);
                assertTrue(!frames.isEmpty(), "AI 应返回 SSE 帧");

                var club = ctx.clubAndStatsService.createClub(uid, 1002L, "冒烟共读 " + stamp, "", true);
                assertTrue(club.getId() > 0, "共读小组应有主键");

                Map<String, Object> state = new LinkedHashMap<>();
                state.put("email", email);
                state.put("uid", uid);
                state.put("bookId", book.getId());
                state.put("objectKey", book.getObjectKey());
                state.put("fileHash", book.getFileHash());
                state.put("annotationUuid", annoUuid);
                state.put("bookmarkId", bookmarkId);
                state.put("clubId", club.getId());
                state.put("clubCode", club.getInviteCode());
                state.put("reviewCardUuid", cardUuid);
                state.put("tokenA", tokenA);
                state.put("tokenB", tokenB);
                state.put("stamp", stamp);
                writeState(stateFile, state);
                System.out.println("[smoke] phase1 完成，state 已写入 " + stateFile.toAbsolutePath()
                        + "（uid=" + uid + ", bookId=" + book.getId() + "）");
            }
        });
    }

    static void runPhase2(TestRunner r, Path stateFile, Repositories repo) {
        r.run("SMOKE", "SM-02", "phase2（新进程）：令牌吊销、业务数据、Redis 计数与 MinIO 原文件全部仍可见", () -> {
            Map<String, Object> state = readState(stateFile);
            long uid = JsonUtil.longVal(state, "uid", 0L);
            long bookId = JsonUtil.longVal(state, "bookId", 0L);
            String objectKey = JsonUtil.str(state, "objectKey", "");
            String annotationUuid = JsonUtil.str(state, "annotationUuid", "");
            String clubCode = JsonUtil.str(state, "clubCode", "");
            String tokenA = JsonUtil.str(state, "tokenA", "");
            String tokenB = JsonUtil.str(state, "tokenB", "");
            assertTrue(uid > 0 && bookId > 0, "状态文件应包含 uid/bookId");
            {
                assertEquals("jdbc+redis", repo.backend(), "phase2 应重新装配到 MySQL + Redis");
                JoyReadContext ctx = new JoyReadContext(repo);

                // 1) Redis 黑名单跨进程生效：被吊销的 tokenA 拒绝，未吊销的 tokenB 仍有效
                boolean revokedAcrossProcess = false;
                try {
                    ctx.jwtProvider.verify(tokenA, "ACCESS");
                } catch (BizException ex) {
                    revokedAcrossProcess = ex.getErrorCode().getCode() == 40102;
                }
                assertTrue(revokedAcrossProcess, "重启后 Redis 黑名单应仍然生效");
                ctx.jwtProvider.verify(tokenB, "ACCESS");

                // 2) MySQL 业务数据仍在
                assertTrue(ctx.bookService.listBookshelf(uid, false).stream()
                                .anyMatch(item -> item.get("bookId") instanceof Number n && n.longValue() == bookId),
                        "书架应仍包含冒烟书籍");
                assertTrue(ctx.bookService.getChapters(uid, bookId).size() >= 1, "章节应仍在");
                var anno = ctx.syncEngine.getAnnotation(annotationUuid);
                assertTrue(anno != null, "批注应仍在");
                assertEquals("跨进程验证笔记", anno.getNoteContent(), "批注内容应一致");
                var progress = ctx.syncEngine.getProgress(uid, bookId);
                assertTrue(progress != null, "阅读进度应仍在");
                assertEquals(33.5, progress.getProgressPercent(), "进度百分比应一致");
                assertEquals(1, ctx.syncEngine.listBookmarks(uid, bookId).size(), "书签应仍在");
                assertTrue(ctx.reviewService.listAllUserCards(uid).size() >= 2, "闪卡应仍在");
                assertTrue(repo.clubs.findByInviteCode(clubCode).isPresent(), "共读小组应仍可按邀请码找到");
                var dashboard = ctx.clubAndStatsService.getDashboard(uid, LocalDate.now());
                assertTrue(((Number) dashboard.get("totalDurationSeconds")).intValue() >= 120,
                        "阅读统计应仍在");

                // 3) Redis 每日新卡计数与 AI 配额（phase1 扣了 1 次）跨进程可见
                assertEquals(1, repo.dailyNewCards.get(uid, LocalDate.now()), "每日新卡计数应仍在 Redis");
                assertEquals(29, repo.quota.remaining(uid, 30), "AI 配额消耗应跨进程保留");

                // 4) MinIO 原文件仍在且可回读重解析
                assertTrue(repo.objects.exists(objectKey), "MinIO 中应仍存在原文件");
                Book reparsed = ctx.bookService.reparseFromStorage(uid, bookId);
                assertEquals(Book.ParseStatus.READY, reparsed.getParseStatus(), "回读重解析应为 READY");
                assertTrue(reparsed.getTotalChapters() >= 1, "重解析应产出章节");
                System.out.println("[smoke] phase2 完成：跨进程校验通过（uid=" + uid + ", bookId=" + bookId + "）");
            }
        });
    }

    private static void writeState(Path file, Map<String, Object> state) {
        try {
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            Files.writeString(file, JsonUtil.stringify(state), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("写入冒烟状态文件失败: " + e.getMessage(), e);
        }
    }

    private static Map<String, Object> readState(Path file) {
        try {
            return JsonUtil.parseObject(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("读取冒烟状态文件失败（请先执行 phase1）: " + e.getMessage(), e);
        }
    }
}
