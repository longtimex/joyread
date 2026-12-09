package com.joyread;

import com.joyread.common.BizException;
import com.joyread.common.PasswordHasher;
import com.joyread.module.auth.User;
import com.joyread.module.auth.UserDevice;
import com.joyread.module.book.Book;
import com.joyread.module.book.BookChapter;
import com.joyread.module.book.UserBookshelf;
import com.joyread.module.club.ClubPost;
import com.joyread.module.club.ReadingClub;
import com.joyread.module.reader.Annotation;
import com.joyread.module.reader.ReadingProgress;
import com.joyread.module.review.ReviewCard;
import com.joyread.store.Bookmark;
import com.joyread.store.DailyStat;
import com.joyread.store.QuotaStore;
import com.joyread.store.Repositories;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static com.joyread.TestRunner.assertEquals;
import static com.joyread.TestRunner.assertTrue;

/**
 * 仓储契约测试（对应《持久化改造方案》7.2）：同一套用例可同时跑 InMemory 与 JDBC 实现，
 * 用于在切换持久化后端时锁定行为一致性。
 *
 * <p>运行：{@code java -cp ... com.joyread.RepositoryContractSuite}。</p>
 */
public final class RepositoryContractCases {

    /**
     * 注册全部契约用例。同一套用例分别以 InMemory 与 JDBC 实现运行，
     * 任何行为偏差都会在切换持久化后端时立即暴露。
     */
    public static void register(TestRunner r, java.util.function.Supplier<Repositories> newRepo) {

        r.run("CONTRACT-USER", "RC-01", "用户插入邮箱唯一、按 ID/邮箱查询与字段回写", () -> {
            Repositories repo = newRepo.get();
            User u = new User(101L, "a@joyread.app", PasswordHasher.hashPassword("Pass2026"), "阿离", "USER");
            assertTrue(repo.users.insert(u), "首次插入应成功");
            assertTrue(!repo.users.insert(new User(102L, "a@joyread.app", "x", "重复", "USER")), "同邮箱重复插入应失败");
            assertEquals(1L, repo.users.count(), "用户计数应为 1");
            u.setNickname("阿离·改");
            repo.users.update(u);
            assertEquals("阿离·改", repo.users.findById(101L).orElseThrow().getNickname(), "回写后应读到新昵称");
            assertEquals("a@joyread.app", repo.users.findByEmail("a@joyread.app").orElseThrow().getEmail(), "邮箱索引应可查");
        });

        r.run("CONTRACT-DEVICE", "RC-02", "设备按 deviceId 唯一、活跃设备过滤与撤销生效", () -> {
            Repositories repo = newRepo.get();
            UserDevice d1 = new UserDevice(1L, 101L, "web-1", "WEB", "Chrome", "jti-1", "hash-1");
            UserDevice d2 = new UserDevice(2L, 101L, "android-1", "ANDROID", "Pixel", "jti-2", "hash-2");
            repo.devices.insert(d1);
            repo.devices.insert(d2);
            assertEquals(2, repo.devices.listByUser(101L).size(), "应有两台设备");
            assertEquals(2, repo.devices.listActiveByUser(101L).size(), "应有两台活跃设备");
            d1.setRevoked(true);
            repo.devices.update(d1);
            assertEquals(1, repo.devices.listActiveByUser(101L).size(), "撤销后仅剩 1 台活跃");
            assertEquals("jti-1", repo.devices.findByDeviceId(101L, "web-1").orElseThrow().getCurrentJti(), "按 deviceId 命中");
        });

        r.run("CONTRACT-BOOK", "RC-03", "书籍哈希索引、公版书过滤与 UPLOADING→PARSING 条件推进", () -> {
            Repositories repo = newRepo.get();
            Book book = new Book(1003L, "测试书", "作者", Book.BookFormat.EPUB, "c".repeat(64), 1024L, "u2/1003.epub", 2L);
            repo.books.insert(book);
            assertEquals(1003L, repo.books.findByFileHash("c".repeat(64)).orElseThrow().getId(), "哈希应能命中");
            assertTrue(repo.books.markParsingIfUploading(1003L), "UPLOADING 应可推进到 PARSING");
            assertTrue(!repo.books.markParsingIfUploading(1003L), "重复推进应被条件更新拒绝");
            book.setParseStatus(Book.ParseStatus.READY);
            book.setPublicSample(true);
            repo.books.update(book);
            assertEquals(1, repo.books.findReadyPublicSamples().size(), "公版且 READY 的书应被检索到");
        });

        r.run("CONTRACT-CHAPTER", "RC-04", "章节整书替换与摘要只读回写", () -> {
            Repositories repo = newRepo.get();
            List<BookChapter> chs = List.of(
                    new BookChapter(11L, 1003L, 1, "第一章", "epubcfi(/6/4[ch01]", "正文一", null),
                    new BookChapter(12L, 1003L, 2, "第二章", "epubcfi(/6/6[ch02]", "正文二", null));
            repo.chapters.replaceBookChapters(1003L, chs);
            assertEquals(2, repo.chapters.listByBook(1003L).size(), "应写入 2 章");
            BookChapter ch = repo.chapters.listByBook(1003L).get(0);
            ch.setSummaryCache("摘要");
            repo.chapters.updateSummaryCache(ch);
            assertEquals("摘要", repo.chapters.listByBook(1003L).get(0).getSummaryCache(), "摘要应回写");
            repo.chapters.replaceBookChapters(1003L, List.of(chs.get(1)));
            assertEquals(1, repo.chapters.listByBook(1003L).size(), "整书替换应覆盖旧章节");
        });

        r.run("CONTRACT-SHELF", "RC-05", "书架 (user,book) 唯一、回收站过滤与状态回写", () -> {
            Repositories repo = newRepo.get();
            UserBookshelf shelf = new UserBookshelf(1L, 101L, 1003L, "默认书架");
            repo.shelves.insert(shelf);
            assertTrue(repo.shelves.findByUserAndBook(101L, 1003L).isPresent(), "同书只应有一条书架记录");
            shelf.setDeleted(true);
            repo.shelves.update(shelf);
            assertEquals(0, repo.shelves.listByUser(101L, false).size(), "正常列表应过滤回收站");
            assertEquals(1, repo.shelves.listByUser(101L, true).size(), "回收站列表应命中");
        });

        r.run("CONTRACT-PROGRESS", "RC-06", "进度 (user,book) 覆盖写与增量游标过滤", () -> {
            Repositories repo = newRepo.get();
            ReadingProgress p1 = new ReadingProgress(101L, 1003L, "txt:c=1:o=0", 10.0, 1, "WEB", 3L, 1000L);
            repo.progress.upsert(p1);
            repo.progress.upsert(new ReadingProgress(101L, 1003L, "txt:c=2:o=0", 20.0, 2, "ANDROID", 5L, 2000L));
            assertEquals(1, repo.progress.listByUser(101L).size(), "同书进度应为 1 条");
            assertEquals(20.0, repo.progress.find(101L, 1003L).orElseThrow().getProgressPercent(), "应保留最新覆盖值");
            assertEquals(1, repo.progress.listByUserSince(101L, 4L).size(), "仅返回 syncVersion > cursor 的记录");
        });

        r.run("CONTRACT-ANNOTATION", "RC-07", "批注按 UUID 幂等覆盖、软删过滤与增量同步", () -> {
            Repositories repo = newRepo.get();
            Annotation a = new Annotation("uuid-1", 101L, 1003L, "HIGHLIGHT", 1,
                    "epubcfi(/6/4,/1:0,/1:8)", "金句", "笔记", "YELLOW", 1L, 1000L);
            repo.annotations.upsert(a);
            a.setNoteContent("笔记 v2");
            repo.annotations.upsert(a);
            assertEquals(1, repo.annotations.listByUser(101L, null, true).size(), "同 UUID 应幂等");
            assertEquals("笔记 v2", repo.annotations.findByUuid("uuid-1").orElseThrow().getNoteContent(), "覆盖写应生效");
            a.setDeleted(true);
            a.setSyncVersion(2L);
            repo.annotations.upsert(a);
            assertEquals(0, repo.annotations.listByUser(101L, null, false).size(), "软删应从常规列表过滤");
            assertEquals(1, repo.annotations.listByUserSince(101L, 0L).size(), "增量拉取应包含软删记录");
        });

        r.run("CONTRACT-BOOKMARK", "RC-08", "书签按 (user,book,locator) 去重与按 ID 删除", () -> {
            Repositories repo = newRepo.get();
            String locator = "epubcfi(/6/8[ch04]!/4/2/1:20)";
            Bookmark bm = new Bookmark(1L, 101L, 1003L, 4, locator, "架构核心页", 1L, 1L);
            repo.bookmarks.insert(bm);
            assertTrue(repo.bookmarks.findByLocator(101L, 1003L, locator).isPresent(), "锚点应可定位");
            assertEquals(1, repo.bookmarks.listByUserAndBook(101L, 1003L).size(), "列表应有 1 条");
            assertTrue(repo.bookmarks.deleteById(101L, 1003L, 1L), "删除应成功");
            assertTrue(!repo.bookmarks.deleteById(101L, 1003L, 1L), "重复删除应返回 false");
        });

        r.run("CONTRACT-REVIEW", "RC-09", "闪卡到期队列与每日新卡额度计数", () -> {
            Repositories repo = newRepo.get();
            ReviewCard card = new ReviewCard("card-1", 101L, 1003L, null,
                    ReviewCard.CardType.QA, "正面", "背面", LocalDate.now());
            repo.reviewCards.insert(card);
            assertEquals(1, repo.reviewCards.listDue(101L, LocalDate.now()).size(), "新卡应进入今日到期队列");
            card.setStatus(ReviewCard.CardStatus.REVIEWING);
            repo.reviewCards.update(card);
            assertEquals(ReviewCard.CardStatus.REVIEWING, repo.reviewCards.findByUuid("card-1").orElseThrow().getStatus(), "状态应回写");
            assertEquals(1, repo.dailyNewCards.increment(101L, LocalDate.now()), "首次计数为 1");
            assertEquals(2, repo.dailyNewCards.increment(101L, LocalDate.now()), "再次计数为 2");
        });

        r.run("CONTRACT-STAT", "RC-10", "每日统计按 (user,date) 覆盖与徽章幂等解锁", () -> {
            Repositories repo = newRepo.get();
            DailyStat st = new DailyStat(101L, LocalDate.now());
            st.addDuration(600);
            st.setGoalAchieved(true);
            repo.dailyStats.save(st);
            assertEquals(600, repo.dailyStats.find(101L, LocalDate.now()).orElseThrow().getDurationSeconds(), "统计应落库");
            assertTrue(repo.badges.insertIfAbsent(101L, "FIRST_READ", "初遇书香", "首次同步", 1L), "首次解锁应返回 true");
            assertTrue(!repo.badges.insertIfAbsent(101L, "FIRST_READ", "初遇书香", "首次同步", 2L), "重复解锁应返回 false");
            assertEquals(1, repo.badges.listByUser(101L).size(), "徽章应去重");
        });

        r.run("CONTRACT-CLUB", "RC-11", "共读小组邀请码唯一、成员上限计数与帖子审核回写", () -> {
            Repositories repo = newRepo.get();
            ReadingClub club = new ReadingClub(501L, "架构共读", "", 101L, 1003L, "JRABCDEF", true);
            repo.clubs.insert(club);
            assertEquals(1, repo.clubs.countMembers(501L), "创建者应自动入组");
            repo.clubs.addMember(501L, 102L);
            assertEquals(2, repo.clubs.countMembers(501L), "成员数应为 2");
            assertEquals(501L, repo.clubs.findByInviteCode("JRABCDEF").orElseThrow().getId(), "邀请码应可定位");
            ClubPost post = new ClubPost(1L, 501L, 102L, "书友", 3, 30.0, "摘录", "想法");
            repo.clubPosts.insert(post);
            post.setAuditStatus(ClubPost.AuditStatus.REJECTED);
            repo.clubPosts.update(post);
            assertEquals(ClubPost.AuditStatus.REJECTED, repo.clubPosts.findById(1L).orElseThrow().getAuditStatus(), "审核状态应回写");
        });

        r.run("CONTRACT-INFRA", "RC-12", "令牌黑名单、登录锁定、幂等缓存与配额租约回滚", () -> {
            Repositories repo = newRepo.get();
            repo.tokenBlacklist.revoke("jti-x", 60_000L);
            assertTrue(repo.tokenBlacklist.isRevoked("jti-x"), "吊销后应命中黑名单");
            int fails = repo.loginAttempts.incrementFailure("lock@joyread.app");
            repo.loginAttempts.lock("lock@joyread.app", System.currentTimeMillis() + 60_000L);
            assertTrue(repo.loginAttempts.lockedUntil("lock@joyread.app") > 0, "锁定后应读到锁定截止时间");
            assertEquals(1, fails, "首次失败计数为 1");
            repo.loginAttempts.reset("lock@joyread.app");
            assertEquals(0L, repo.loginAttempts.lockedUntil("lock@joyread.app"), "重置后应解除锁定");

            repo.idempotency.put(101L, "req-1", Map.of("newCursor", 9), 60_000L);
            assertEquals(9, ((Number) repo.idempotency.find(101L, "req-1").orElseThrow().get("newCursor")).intValue(), "幂等缓存应命中");

            QuotaStore.QuotaLease lease = repo.quota.tryAcquire(101L, 2, 5);
            assertEquals(1, lease.remaining(), "扣减一次后剩余应为 1");
            repo.quota.rollback(101L, lease);
            assertEquals(2, repo.quota.remaining(101L, 2), "回滚后配额应恢复");
            try {
                repo.quota.tryAcquire(101L, 0, 5);
                throw new AssertionError("配额为 0 时应抛出异常");
            } catch (BizException ex) {
                assertEquals(40305, ex.getErrorCode().getCode(), "应返回 AI 配额耗尽错误码");
            }
        });

        r.run("CONTRACT-PK", "RC-16", "主键由存储后端分配：id<=0 插入后回填且互不重复", () -> {
            Repositories repo = newRepo.get();
            User u1 = new User(0L, "pk1@joyread.app", PasswordHasher.hashPassword("Pass2026"), "一号", "USER");
            User u2 = new User(0L, "pk2@joyread.app", PasswordHasher.hashPassword("Pass2026"), "二号", "USER");
            assertTrue(repo.users.insert(u1) && repo.users.insert(u2), "两次插入应成功");
            assertTrue(u1.getId() > 0 && u2.getId() > 0, "插入后应回填主键");
            assertTrue(u1.getId() != u2.getId(), "主键不得重复");

            Book b1 = new Book(0L, "自增书一", "作者", Book.BookFormat.EPUB, "e".repeat(64), 1024L, "u1/a.epub", 301L);
            Book b2 = new Book(0L, "自增书二", "作者", Book.BookFormat.EPUB, "f".repeat(64), 1024L, "u1/b.epub", 301L);
            repo.books.insert(b1);
            repo.books.insert(b2);
            assertTrue(b1.getId() > 0 && b1.getId() != b2.getId(), "书籍主键应自增且不重复");

            UserBookshelf shelf = new UserBookshelf(0L, 301L, b1.getId(), "默认书架");
            repo.shelves.insert(shelf);
            assertTrue(shelf.getId() > 0, "书架主键应回填");

            Bookmark bm = new Bookmark(0L, 301L, b1.getId(), 1, "epubcfi(/6/4!/4/2/1:0)", "书签", 1L, 1L);
            repo.bookmarks.insert(bm);
            assertTrue(bm.getId() > 0, "书签主键应回填");
        });

    }
}
