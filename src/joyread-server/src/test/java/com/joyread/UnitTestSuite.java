package com.joyread;

import com.joyread.common.BizException;
import com.joyread.common.ErrorCode;
import com.joyread.common.PasswordHasher;
import com.joyread.module.ai.AiCompanionService;
import com.joyread.module.auth.User;
import com.joyread.module.book.Book;
import com.joyread.module.book.BookParserStrategy;
import com.joyread.module.club.ClubPost;
import com.joyread.module.club.ReadingClub;
import com.joyread.module.reader.Annotation;
import com.joyread.module.review.ReviewCard;
import com.joyread.module.review.Sm2Scheduler;
import com.joyread.module.sync.SyncEngine;
import com.joyread.server.JoyReadContext;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;

import static com.joyread.TestRunner.*;

/**
 * 悦读云后端核心模块单元测试套件（24 个细粒度单元测试用例，覆盖 8 大核心模块与边界异常）
 */
public class UnitTestSuite {
    public static void execute(TestRunner r) {
        System.out.println("\n================ [1] 后端单元测试套件 (Unit Tests) ================");

        r.run("UNIT-AUTH", "UT-01", "邮箱密码注册与 3 分钟冷启动自动预置试读书及闪卡", () -> {
            JoyReadContext ctx = new JoyReadContext();
            Map<String, Object> session = ctx.authService.register("alice@joyread.app", "Pass2026", "爱丽丝", "web-1", "WEB", "Chrome");
            long uid = ((Number) ((Map<?, ?>) session.get("user")).get("id")).longValue();
            assertTrue(session.get("accessToken") != null, "应签发 AccessToken");
            assertEquals(2, ctx.bookService.listBookshelf(uid, false).size(), "冷启动应自动预置2本公版试读书");
            assertEquals(2, ctx.reviewService.getTodayDueQueue(uid, LocalDate.now()).size(), "冷启动应自动预置2张示例闪卡");
        });

        r.run("UNIT-AUTH", "UT-02", "弱密码与非法邮箱格式校验拦截 (BR-01)", () -> {
            JoyReadContext ctx = new JoyReadContext();
            assertThrows(BizException.class, () -> ctx.authService.register("bad-email", "Pass2026", "X", "d1", "WEB", "C"), "非法邮箱应拦截");
            assertThrows(BizException.class, () -> ctx.authService.register("ok@joyread.app", "12345678", "X", "d1", "WEB", "C"), "纯数字密码应拦截");
        });

        r.run("UNIT-AUTH", "UT-03", "连续 5 次错密防爆破锁定账号 15 分钟 (BR-02)", () -> {
            JoyReadContext ctx = new JoyReadContext();
            for (int i = 0; i < 5; i++) {
                assertThrows(BizException.class, () -> ctx.authService.login("lin@joyread.app", "WrongPwd99", "d1", "WEB", "C"), "错密应失败");
            }
            try {
                ctx.authService.login("lin@joyread.app", "Reader2026", "d1", "WEB", "C");
                throw new AssertionError("第6次应触发锁定");
            } catch (BizException ex) {
                assertEquals(ErrorCode.ACCOUNT_LOCKED, ex.getErrorCode(), "应返回 40103 锁定错误码");
            }
        });

        r.run("UNIT-AUTH", "UT-04", "在线设备强制踢出下线使原 JWT 失效 (40102)", () -> {
            JoyReadContext ctx = new JoyReadContext();
            Map<String, Object> s1 = ctx.authService.login("lin@joyread.app", "Reader2026", "android-01", "ANDROID", "Pixel");
            String token = (String) s1.get("accessToken");
            List<Map<String, Object>> devs = ctx.authService.listDevices(2L);
            long devRecId = ((Number) devs.get(0).get("id")).longValue();
            ctx.authService.revokeDevice(2L, devRecId);
            try {
                ctx.jwtProvider.verify(token, "ACCESS");
                throw new AssertionError("被踢设备令牌应失效");
            } catch (BizException ex) {
                assertEquals(ErrorCode.DEVICE_REVOKED, ex.getErrorCode(), "应返回 40102 设备下线错误码");
            }
        });

        r.run("UNIT-AUTH", "UT-05", "个人全量笔记与书单 ZIP 一键归档 (FR-01-4)", () -> {
            JoyReadContext ctx = new JoyReadContext();
            byte[] zip = ctx.authService.exportUserArchiveZip(2L, "# 笔记内容", Map.of("count", 2));
            assertTrue(zip.length > 50 && zip[0] == 0x50 && zip[1] == 0x4B, "应生成有效 ZIP 文件头");
        });

        r.run("UNIT-BOOK", "UT-06", "电子书 SHA-256 去重秒传与单文件 100MB 限制", () -> {
            JoyReadContext ctx = new JoyReadContext();
            assertThrows(BizException.class, () -> ctx.bookService.preUpload(2L, "huge.pdf", "PDF", "c".repeat(64), 105L * 1024 * 1024), "超100MB应拦截");
            Map<String, Object> hit = ctx.bookService.preUpload(2L, "小王子副本.epub", "EPUB", "a".repeat(64), 512000L);
            assertEquals(true, hit.get("instantHit"), "相同SHA-256哈希应命中秒传");
        });

        r.run("UNIT-BOOK", "UT-07", "EPUB 魔数校验拦截伪造后缀与 XSS 脚本白名单消毒", () -> {
            JoyReadContext ctx = new JoyReadContext();
            byte[] fakeBytes = "NOT_A_ZIP_HEADER".getBytes(StandardCharsets.UTF_8);
            Map<String, Object> pre = ctx.bookService.preUpload(2L, "fake.epub", "EPUB", PasswordHasher.sha256Hex(fakeBytes), fakeBytes.length);
            long bid = ((Number) pre.get("bookId")).longValue();
            assertThrows(BizException.class, () -> ctx.bookService.completeUploadAndParse(2L, bid, fakeBytes), "伪造EPUB魔数应拦截");
            assertEquals(Book.ParseStatus.FAILED, ctx.bookService.getBookOrThrow(bid).getParseStatus(), "失败后状态应置为 FAILED");

            String dirtyHtml = "<p onclick=\"alert(1)\">安全正文</p><script>steal()</script><iframe src='javascript:evil()'></iframe>";
            String clean = BookParserStrategy.sanitizeHtml(dirtyHtml);
            assertTrue(!clean.contains("<script") && !clean.contains("onclick") && !clean.contains("javascript:") && clean.contains("安全正文"),
                    "XSS 消毒应清除全部危险标签并保留正文");
        });

        r.run("UNIT-BOOK", "UT-08", "TXT 正则自动识别中文章节并生成 txt:c=N 偏移锚点", () -> {
            byte[] txt = "第1章 启程\n少年背上行囊离开小镇。\n第2章 迷雾森林\n他们在树林深处发现了古老石碑。".getBytes(StandardCharsets.UTF_8);
            BookParserStrategy.ParsedBook parsed = new BookParserStrategy.TxtParser().parse("奇幻旅途", txt);
            assertEquals(2, parsed.chapters().size(), "应自动切分为2个章节");
            assertTrue(parsed.chapters().get(1).startLocator().startsWith("txt:c=2&o="), "应生成合法TXT偏移定位");
        });

        r.run("UNIT-BOOK", "UT-09", "网页长文一键剪藏去广告转标准 EPUB 归入稍后阅读", () -> {
            JoyReadContext ctx = new JoyReadContext();
            String html = "<html><head><title>深入解析Raft一致性</title><script>ad()</script></head><body><nav>导航广告</nav><article>Raft通过领导者选举与日志复制实现强一致分布式共识。</article></body></html>";
            Book clipped = ctx.bookService.clipWebArticle(2L, "https://blog.example.com/raft", html);
            assertEquals(Book.ParseStatus.READY, clipped.getParseStatus(), "剪藏书籍应解析就绪");
            assertEquals("稍后阅读", ctx.bookService.getShelfItem(2L, clipped.getId()).getCategoryName(), "应自动归入稍后阅读分组");
        });

        r.run("UNIT-BOOK", "UT-10", "书架回收站逻辑删除与 30 天内无损恢复 (BR-09)", () -> {
            JoyReadContext ctx = new JoyReadContext();
            ctx.bookService.moveToRecycleBin(2L, 1001L);
            assertEquals(1, ctx.bookService.listBookshelf(2L, true).size(), "回收站应包含1本书");
            ctx.bookService.restoreFromRecycleBin(2L, 1001L);
            assertEquals(0, ctx.bookService.listBookshelf(2L, true).size(), "恢复后回收站应为空");
            assertEquals(2, ctx.bookService.listBookshelf(2L, false).size(), "主书架应恢复2本书");
        });

        r.run("UNIT-SYNC", "UT-11", "跨端统一 Locator 锚点格式校验 (EPUB/PDF/TXT)", () -> {
            assertTrue(SyncEngine.isValidLocator("epubcfi(/6/14[ch05]!/4/2/1:32)"), "EPUB CFI 合法");
            assertTrue(SyncEngine.isValidLocator("pdf:p=118&y=0.42"), "PDF 页码比例合法");
            assertTrue(SyncEngine.isValidLocator("txt:c=12&o=1840"), "TXT 偏移合法");
            assertTrue(!SyncEngine.isValidLocator("invalid-pos"), "非法定位应拒绝");
        });

        r.run("UNIT-SYNC", "UT-12", "跨端增量推送幂等去重 (clientRequestId)", () -> {
            JoyReadContext ctx = new JoyReadContext();
            Map<String, Object> req = Map.of(
                    "deviceId", "android-1", "clientRequestId", "idem-req-001",
                    "progressUpdates", List.of(Map.of("bookId", 1002L, "locator", "epubcfi(/6/6!/4/2/1:12)",
                            "progressPercent", 45.0, "currentChapterIndex", 2, "devicePlatform", "ANDROID"))
            );
            Map<String, Object> r1 = ctx.syncEngine.push(2L, req);
            Map<String, Object> r2 = ctx.syncEngine.push(2L, req);
            assertEquals(r1.get("newCursor"), r2.get("newCursor"), "相同 clientRequestId 重复提交应幂等返回相同游标");
        });

        r.run("UNIT-SYNC", "UT-13", "离线并发编辑同一批注触发 LWW 合并与冲突副本零丢字", () -> {
            JoyReadContext ctx = new JoyReadContext();
            String uuid = UUID.randomUUID().toString();
            long t0 = System.currentTimeMillis();
            // 首次写入
            Map<String, Object> r1 = ctx.syncEngine.push(2L, Map.of("deviceId", "web-1",
                    "annotationChanges", List.of(Map.of("uuid", uuid, "bookId", 1002L, "chapterIndex", 2,
                            "locatorRange", "epubcfi(/6/6!/4/2,/1:0,/1:20)", "quoteText", "SM-2算法",
                            "noteContent", "初始批注", "baseVersion", 0, "clientUpdatedAt", t0))));
            long v1 = ((Number) r1.get("newCursor")).longValue();
            // Web 端更新至 v2
            ctx.syncEngine.push(2L, Map.of("deviceId", "web-1",
                    "annotationChanges", List.of(Map.of("uuid", uuid, "bookId", 1002L, "chapterIndex", 2,
                            "locatorRange", "epubcfi(/6/6!/4/2,/1:0,/1:20)", "quoteText", "SM-2算法",
                            "noteContent", "Web端新版批注", "baseVersion", v1, "clientUpdatedAt", t0 + 1000))));
            // Android 离线基于旧版本 v1 更新（时间更新）
            Map<String, Object> r3 = ctx.syncEngine.push(2L, Map.of("deviceId", "android-1",
                    "annotationChanges", List.of(Map.of("uuid", uuid, "bookId", 1002L, "chapterIndex", 2,
                            "locatorRange", "epubcfi(/6/6!/4/2,/1:0,/1:20)", "quoteText", "SM-2算法",
                            "noteContent", "Android离线最新批注", "baseVersion", v1, "clientUpdatedAt", t0 + 2000))));
            List<?> conflicts = (List<?>) r3.get("conflicts");
            assertEquals(1, conflicts.size(), "应检测到1条并发冲突");
            Annotation saved = ctx.syncEngine.getAnnotation(uuid);
            assertEquals("Android离线最新批注", saved.getNoteContent(), "LWW应保留时间戳较新版本");
            assertEquals(1, saved.getConflictBackups().size(), "被覆盖的 Web 端旧文必须归档至冲突副本确保零丢字");
        });

        r.run("UNIT-SYNC", "UT-14", "72 小时跨天续读自动弹出前情回顾与读速剩余时间估算", () -> {
            JoyReadContext ctx = new JoyReadContext();
            ctx.syncEngine.push(2L, Map.of("deviceId", "web-1",
                    "progressUpdates", List.of(Map.of("bookId", 1002L, "locator", "epubcfi(/6/8!/4/2/1:0)",
                            "progressPercent", 60.0, "currentChapterIndex", 3, "devicePlatform", "WEB"))));
            Map<String, Object> recap = ctx.syncEngine.getPreviouslyOnRecapAndEta(2L, 1002L, 380, 96);
            assertEquals(true, recap.get("showRecap"), "超过72小时且位于第3章应展示前情回顾");
            assertEquals(2, ((List<?>) recap.get("recapPoints")).size(), "应回顾前两章核心要点");
            assertTrue(((Number) recap.get("bookRemainMinutes")).intValue() >= 1, "应输出正整数剩余分钟数");
        });

        r.run("UNIT-SM2", "UT-15", "SM-2 算法递增调度（1天 -> 6天 -> round(I*EF)）与晋升 MASTERED", () -> {
            Sm2Scheduler sm2 = new Sm2Scheduler();
            LocalDate d = LocalDate.of(2026, 12, 8);
            ReviewCard card = new ReviewCard("c1", 2L, 1002L, null, ReviewCard.CardType.QA, "Q", "A", d);
            sm2.applyRating(card, 4, d); // 熟练 Q=5 -> I=1, EF=2.6
            assertEquals(1, card.getIntervalDays(), "首次通过间隔应为1天");
            sm2.applyRating(card, 4, d.plusDays(1)); // I=6, EF=2.7
            assertEquals(6, card.getIntervalDays(), "二次通过间隔应为6天");
            sm2.applyRating(card, 3, d.plusDays(7)); // I=round(6*2.7)=16
            assertEquals(16, card.getIntervalDays(), "三次通过间隔应按 I*EF 递推");
            card.setIntervalDays(50);
            sm2.applyRating(card, 4, d.plusDays(23)); // 50*2.7=135 >= 90 -> MASTERED
            assertEquals(ReviewCard.CardStatus.MASTERED, card.getStatus(), "间隔>=90天且连续高分应晋升 MASTERED");
        });

        r.run("UNIT-SM2", "UT-16", "SM-2 遗忘评分(1=忘记)重置 reps=0 并降级 RELEARNING 与 EF 下限 1.30", () -> {
            Sm2Scheduler sm2 = new Sm2Scheduler();
            LocalDate d = LocalDate.of(2026, 12, 8);
            ReviewCard card = new ReviewCard("c2", 2L, 1002L, null, ReviewCard.CardType.CLOZE, "Q", "A", d);
            card.setStatus(ReviewCard.CardStatus.REVIEWING);
            card.setRepetitions(4);
            card.setIntervalDays(30);
            card.setEaseFactor(1.32);
            sm2.applyRating(card, 2, d); // 模糊 Q=3 -> EF下调但受1.30下限保护
            assertTrue(card.getEaseFactor() >= 1.30, "EF 不得低于 1.30 下限");
            sm2.applyRating(card, 1, d); // 忘记
            assertEquals(0, card.getRepetitions(), "遗忘应重置连续次数为0");
            assertEquals(ReviewCard.CardStatus.RELEARNING, card.getStatus(), "遗忘应转为 RELEARNING");
        });

        r.run("UNIT-GRAPH", "UT-17", "跨书知识星图聚合 #标签 与 [[双链概念]] 及 Markdown 导出", () -> {
            JoyReadContext ctx = new JoyReadContext();
            ctx.syncEngine.push(2L, Map.of("deviceId", "web-1", "annotationChanges", List.of(
                    Map.of("uuid", "a-1", "bookId", 1002L, "chapterIndex", 1, "locatorRange", "epubcfi(/6/4!/4/2,/1:0,/1:8)",
                           "quoteText", "高内聚低耦合", "noteContent", "结合 [[信息隐藏]] 理解 #系统架构", "tags", List.of("架构"))
            )));
            Map<String, Object> graph = ctx.knowledgeGraphService.buildGraph(2L);
            assertTrue(((Number) graph.get("nodeCount")).intValue() >= 5, "星图应包含书籍、笔记、标签与双链概念节点");
            String md = ctx.knowledgeGraphService.exportMarkdown(2L, 1002L);
            assertTrue(md.contains("> 高内聚低耦合") && md.contains("[[信息隐藏]]"), "Markdown 导出应保留引用块与批注");
        });

        r.run("UNIT-AI", "UT-18", "AI 章节切片检索 Top-3 召回与带原文出处 SSE 流式回答", () -> {
            JoyReadContext ctx = new JoyReadContext();
            List<AiCompanionService.SseFrame> frames = ctx.aiCompanionService.streamChat(
                    2L, 1002L, 3, "QA", "ISA与虚拟地址", "机器级编程依赖哪两种核心抽象？", false);
            assertEquals("meta", frames.get(0).event(), "首帧应为 meta");
            assertEquals("done", frames.get(frames.size() - 1).event(), "尾帧应为 done");
            String answer = frames.stream().filter(f -> "delta".equals(f.event()))
                    .map(f -> String.valueOf(f.data().get("content"))).reduce("", String::concat);
            assertTrue(answer.contains("[出处: 第3章]"), "回答应带原文出处标注");
        });

        r.run("UNIT-AI", "UT-19", "AI 章节摘要 7 天缓存命中不扣配额 + 外部故障熔断自动退还配额", () -> {
            JoyReadContext ctx = new JoyReadContext();
            int before = ctx.aiQuotaGuard.getRemaining(2L, 30);
            List<AiCompanionService.SseFrame> cached = ctx.aiCompanionService.streamChat(2L, 1002L, 1, "SUMMARY", "", "总结本章", false);
            assertEquals(true, cached.get(0).data().get("cacheHit"), "已有摘要缓存应直接命中");
            assertEquals(before, ctx.aiQuotaGuard.getRemaining(2L, 30), "命中缓存不应扣减每日配额");

            List<AiCompanionService.SseFrame> failed = ctx.aiCompanionService.streamChat(2L, 1002L, 2, "QA", "", "测试超时", true);
            assertEquals("error", failed.get(0).event(), "上游故障应返回降级 error 帧");
            assertEquals(before, ctx.aiQuotaGuard.getRemaining(2L, 30), "上游故障必须自动回滚退还预扣配额");
        });

        r.run("UNIT-AI", "UT-20", "AI 伴读每分钟 5 次滑动窗口限流拦截 (40305)", () -> {
            JoyReadContext ctx = new JoyReadContext();
            for (int i = 0; i < 5; i++) {
                ctx.aiCompanionService.streamChat(2L, 1002L, 1, "QA", "", "问题" + i, false);
            }
            try {
                ctx.aiCompanionService.streamChat(2L, 1002L, 1, "QA", "", "第6次触发限流", false);
                throw new AssertionError("第6次请求应触发每分钟限流");
            } catch (BizException ex) {
                assertEquals(ErrorCode.AI_QUOTA_EXCEEDED, ex.getErrorCode(), "应返回 40305 限流错误码");
            }
        });

        r.run("UNIT-CLUB", "UT-21", "防剧透共读圈服务端按阅读进度擦除超前章节正文 (BR-24)", () -> {
            JoyReadContext ctx = new JoyReadContext();
            Map<String, Object> u3 = ctx.authService.register("wang@joyread.app", "Wang2026", "王同学", "m2", "ANDROID", "Mi");
            long wangId = ((Number) ((Map<?, ?>) u3.get("user")).get("id")).longValue();
            ReadingClub club = ctx.clubAndStatsService.createClub(2L, 1001L, "共读小王子", "防剧透测试", true);
            ctx.clubAndStatsService.joinClubByCode(wangId, club.getInviteCode());
            // 林同学发布第3章想法，王同学进度停留在第1章
            ClubPost p = ctx.clubAndStatsService.publishPost(2L, club.getId(), "B612玫瑰", "第3章关于驯养的感悟", 3);
            ctx.syncEngine.push(wangId, Map.of("deviceId", "m2", "progressUpdates",
                    List.of(Map.of("bookId", 1001L, "locator", "epubcfi(/6/4!/4/2/1:0)", "progressPercent", 10.0, "currentChapterIndex", 1))));

            List<Map<String, Object>> feedForWang = ctx.clubAndStatsService.listClubPosts(wangId, club.getId());
            assertEquals(true, feedForWang.get(0).get("spoilerMasked"), "王同学仅读到第1章，第3章想法必须服务端折叠脱敏");
            assertEquals(null, feedForWang.get(0).get("content"), "脱敏状态下服务端绝不返回明文内容");

            // 王同学主动手动解锁查看剧透
            Map<String, Object> revealed = ctx.clubAndStatsService.revealSingleSpoilerPost(wangId, club.getId(), p.getId());
            assertEquals("第3章关于驯养的感悟", revealed.get("content"), "显式点击解锁后应返回单条明文");
        });

        r.run("UNIT-CLUB", "UT-22", "社区发帖敏感词风控实时拦截 (40306)", () -> {
            JoyReadContext ctx = new JoyReadContext();
            ReadingClub club = ctx.clubAndStatsService.createClub(2L, 1001L, "读书会", "desc", true);
            try {
                ctx.clubAndStatsService.publishPost(2L, club.getId(), "", "这里有盗版外链下载", 1);
                throw new AssertionError("敏感词应拦截");
            } catch (BizException ex) {
                assertEquals(ErrorCode.SENSITIVE_CONTENT, ex.getErrorCode(), "应返回 40306 敏感词错误码");
            }
        });

        r.run("UNIT-STAT", "UT-23", "挂机防刷时长上限(3分钟)、个人读速平滑更新与连胜保护卡抵扣", () -> {
            JoyReadContext ctx = new JoyReadContext();
            LocalDate today = LocalDate.of(2026, 12, 8);
            // 模拟前天达标、昨天断签、今天达标
            ctx.clubAndStatsService.recordReadingHeartbeat(2L, 180, 1200, today.minusDays(2));
            for (int i = 0; i < 15; i++) ctx.clubAndStatsService.recordReadingHeartbeat(2L, 180, 1000, today.minusDays(2));
            for (int i = 0; i < 16; i++) ctx.clubAndStatsService.recordReadingHeartbeat(2L, 180, 1000, today);
            // 单次传 600 秒挂机样本应被截断为 180 秒
            Map<String, Object> hb = ctx.clubAndStatsService.recordReadingHeartbeat(2L, 600, 1000, today.plusDays(1));
            assertEquals(180, hb.get("todayDurationSeconds"), "单次心跳超过3分钟应截断为180秒防挂机");
            // 昨天断签，使用连胜保护卡抵扣后连胜天数应保持 3 天
            assertTrue(ctx.clubAndStatsService.applyStreakFreezeIfMissed(2L, today.minusDays(1)), "应自动抵扣1张连胜保护卡");
            assertEquals(3, ctx.clubAndStatsService.calculateCurrentStreak(2L, today), "使用连胜保护卡后连续打卡应保持3天不断档");
        });

        r.run("UNIT-ADMIN", "UT-24", "RBAC 权限隔离（普通用户越权访问管理接口返回 40301）与举报下架审计", () -> {
            JoyReadContext ctx = new JoyReadContext();
            try {
                ctx.adminService.getSystemOverview("USER");
                throw new AssertionError("普通用户应被拦截");
            } catch (BizException ex) {
                assertEquals(ErrorCode.FORBIDDEN, ex.getErrorCode(), "普通用户访问后台应返回 40301");
            }
            ReadingClub club = ctx.clubAndStatsService.createClub(2L, 1001L, "公开圈", "d", false);
            ClubPost p = ctx.clubAndStatsService.publishPost(2L, club.getId(), "", "争议发言", 1);
            ctx.adminService.auditClubPost(1L, "ADMIN", p.getId(), false, "举报核实下架");
            assertEquals(0, ctx.clubAndStatsService.listClubPosts(2L, club.getId()).size(), "下架后前端讨论流不再展示");
            assertEquals(1, ctx.adminService.getAuditLogs("ADMIN").size(), "管理员操作必须留存审计日志");
        });

        r.run("UNIT-SEC", "UT-25", "RefreshToken 单次轮换防重放与封禁账号令牌立即失效", () -> {
            JoyReadContext ctx = new JoyReadContext();
            Map<String, Object> s1 = ctx.authService.login("lin@joyread.app", "Reader2026", "web-rot", "WEB", "Chrome");
            String rt1 = (String) s1.get("refreshToken");
            String at1 = (String) s1.get("accessToken");
            Map<String, Object> s2 = ctx.authService.refresh(rt1);
            assertTrue(s2.get("accessToken") != null, "首次刷新应成功");
            assertThrows(BizException.class, () -> ctx.authService.refresh(rt1), "已消费的旧 RefreshToken 禁止重放");
            assertThrows(BizException.class, () -> ctx.jwtProvider.verify(at1, "ACCESS"), "刷新后上一代 AccessToken 应被作废");

            // 封禁用户后立即撤销所有在线设备令牌
            ctx.adminService.updateUserStatusOrQuota(1L, "ADMIN", 2L, false, null);
            assertThrows(BizException.class, () -> ctx.jwtProvider.verify((String) s2.get("accessToken"), "ACCESS"),
                    "封禁用户后当前设备令牌应立即失效");

            // 验证 SQL 种子脚本的 PBKDF2 密码哈希与 PasswordHasher 完全兼容
            assertTrue(PasswordHasher.verifyPassword("Admin2026",
                    "pbkdf2$60000$l9/PequEVmKHFfofJOBBnw==$4Av3j/bBSaEkc4jQhKSf2+EzFfCHJKYfHTtpBNoNP1Y="),
                    "SQL 种子管理员密码哈希必须可验证通过");
            assertTrue(PasswordHasher.verifyPassword("Reader2026",
                    "pbkdf2$60000$8ATdVPl8lnvIIcAliaRC3Q==$2ReAip+oOCL5pEe54+mbWirmZg0kv0Y0+fXh2Y1iLKg="),
                    "SQL 种子演示读者密码哈希必须可验证通过");
        });

        r.run("UNIT-SEC", "UT-26", "禁止覆盖公版试读书、SHA-256 严格校验与章节接口返回正文", () -> {
            JoyReadContext ctx = new JoyReadContext();
            assertThrows(BizException.class, () -> ctx.bookService.completeUploadAndParse(
                    2L, 1001L, "fake".getBytes(StandardCharsets.UTF_8)), "普通用户绝不可覆盖公版试读书");
            assertThrows(BizException.class, () -> ctx.bookService.preUpload(
                    2L, "bad.txt", "TXT", "", 100L), "空 fileHash 必须拦截防止秒传串书");
            Map<String, Object> chMap = ctx.bookService.getChapters(2L, 1002L).get(0).toMap();
            assertTrue(chMap.get("plainTextExcerpt") != null && !String.valueOf(chMap.get("plainTextExcerpt")).isBlank(),
                    "BookChapter.toMap() 必须包含 plainTextExcerpt 供阅读器渲染正文");
        });

        r.run("UNIT-SEC", "UT-27", "多轮递归 XSS 净化防绕过（斜杠事件属性/嵌套标签/svg）与真实 ZIP EPUB 剪藏", () -> {
            String bypass = "<scr<script>ipt>alert(1)</script><img/onerror=alert(2) src=x><svg onload=alert(3)><a href=\"j&#97;vascript:evil()\">正文</a>";
            String clean = BookParserStrategy.sanitizeHtml(bypass);
            assertTrue(!clean.toLowerCase(Locale.ROOT).contains("script")
                    && !clean.toLowerCase(Locale.ROOT).contains("onerror")
                    && !clean.toLowerCase(Locale.ROOT).contains("<svg")
                    && clean.contains("正文"), "高危绕过 XSS 向量必须彻底清除且保留正文");
        });

        r.run("UNIT-SEC", "UT-28", "共读圈非成员越权读取拦截（IDOR）与私有书目导出权限隔离", () -> {
            JoyReadContext ctx = new JoyReadContext();
            Map<String, Object> outsider = ctx.authService.register("outsider@joyread.app", "Pass2026", "外人", "d-o", "WEB", "C");
            long outsiderId = ((Number) ((Map<?, ?>) outsider.get("user")).get("id")).longValue();
            ReadingClub club = ctx.clubAndStatsService.createClub(2L, 1001L, "私密小组", "仅成员可见", true);
            ClubPost p = ctx.clubAndStatsService.publishPost(2L, club.getId(), "引文", "内部讨论内容", 2);

            assertThrows(BizException.class, () -> ctx.clubAndStatsService.listClubPosts(outsiderId, club.getId()),
                    "非小组成员禁止查看讨论列表");
            assertThrows(BizException.class, () -> ctx.clubAndStatsService.revealSingleSpoilerPost(outsiderId, club.getId(), p.getId()),
                    "非小组成员禁止解锁单条帖子");

            // 私有书目导出隔离
            byte[] privBytes = "第1章 机密\n仅上传者本人可读。".getBytes(StandardCharsets.UTF_8);
            Map<String, Object> pre = ctx.bookService.preUpload(2L, "私密笔记.txt", "TXT", PasswordHasher.sha256Hex(privBytes), privBytes.length);
            long privBookId = ((Number) pre.get("bookId")).longValue();
            ctx.bookService.completeUploadAndParse(2L, privBookId, privBytes);
            assertThrows(BizException.class, () -> ctx.knowledgeGraphService.exportMarkdown(outsiderId, privBookId),
                    "非书主禁止通过导出接口探测私有书目元数据");
        });

        r.run("UNIT-HTTP", "UT-29", "非法 JSON/查询编码返回 400 及部分更新 null 不覆盖原值", () -> {
            JoyReadContext ctx = new JoyReadContext();
            com.joyread.server.JoyReadApiDispatcher api = new com.joyread.server.JoyReadApiDispatcher(ctx);
            var badQuery = api.dispatch("GET", "/health?q=%ZZ", Map.of(), "");
            assertEquals(400, badQuery.statusCode(), "非法 percent-encoding 应优雅返回 400");
            var badJson = api.dispatch("POST", "/api/v1/auth/login", Map.of(), "{bad_json");
            assertEquals(400, badJson.statusCode(), "非法 JSON 语法应返回 400 而非 500");

            Map<String, Object> pref1 = ctx.authService.updateStructuredPreferences(2L, Map.of("fontSize", 22));
            assertEquals(22, pref1.get("fontSize"), "字号应更新为 22");
            Map<String, Object> nullPatch = new HashMap<>();
            nullPatch.put("fontSize", null);
            Map<String, Object> pref2 = ctx.authService.updateStructuredPreferences(2L, nullPatch);
            assertEquals(22, pref2.get("fontSize"), "传 null 不应将已保存字号重置为默认值 16");
        });

        r.run("UNIT-BOOK", "UT-30", "网页剪藏保留多段落结构、生成标准 OPF 清单并支持 URL-only 降级", () -> {
            JoyReadContext ctx = new JoyReadContext();
            var multiPara = ctx.webClipperService.extractAndPackEpub(
                    "https://blog.joyread.app/epub-spec",
                    "<html><head><title>EPUB排版规范</title></head><body><article><p>第一段精读论述内容。</p><p>第二段独立成段不粘连。</p></article></body></html>"
            );
            assertEquals("EPUB排版规范", multiPara.title(), "应提取网页标题");
            boolean hasOpf = false;
            String xhtmlContent = "";
            try (java.util.zip.ZipInputStream zis = new java.util.zip.ZipInputStream(
                    new java.io.ByteArrayInputStream(multiPara.epubBytes()), StandardCharsets.UTF_8)) {
                java.util.zip.ZipEntry ze;
                while ((ze = zis.getNextEntry()) != null) {
                    if ("OEBPS/content.opf".equals(ze.getName())) hasOpf = true;
                    if ("OEBPS/content.xhtml".equals(ze.getName())) {
                        xhtmlContent = new String(zis.readAllBytes(), StandardCharsets.UTF_8);
                    }
                    zis.closeEntry();
                }
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
            assertTrue(hasOpf, "打包 EPUB 应包含标准 OEBPS/content.opf 包清单");
            assertTrue(xhtmlContent.contains("<p>第一段精读论述内容。</p>") && xhtmlContent.contains("<p>第二段独立成段不粘连。</p>"),
                    "网页剪藏应保留多段落 <p> 标签而非压平为单行");

            Book urlOnlyBook = ctx.bookService.clipWebArticle(2L, "https://blog.joyread.app/mobile-share-only", "");
            assertEquals(Book.ParseStatus.READY, urlOnlyBook.getParseStatus(), "URL-only 剪藏请求应降级生成可读快照而非抛错");
        });
    }
}
