package com.joyread.module.sync;

import com.joyread.common.BizException;
import com.joyread.common.DomainEventBus;
import com.joyread.common.ErrorCode;
import com.joyread.common.JsonUtil;
import com.joyread.module.book.BookChapter;
import com.joyread.module.book.BookService;
import com.joyread.module.book.UserBookshelf;
import com.joyread.module.reader.Annotation;
import com.joyread.module.reader.ReadingProgress;
import com.joyread.store.AnnotationRepository;
import com.joyread.store.Bookmark;
import com.joyread.store.BookmarkRepository;
import com.joyread.store.IdempotencyStore;
import com.joyread.store.ProgressRepository;
import com.joyread.store.Repositories;
import com.joyread.store.SyncCursorRepository;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 跨端增量同步引擎（FR-03 / FR-07，严格对齐 SDS 图 3.4.2-A 算法）：
 * - 用户级同步锁 + clientRequestId 幂等 + 时钟漂移校正 + 递增游标 Pull/Push
 *
 * <p>持久化改造后：进度/批注/书签落仓储，用户同步游标走 {@link SyncCursorRepository}
 * （JDBC 实现为 {@code SELECT ... FOR UPDATE} 行锁），幂等结果走 {@link IdempotencyStore}（生产 Redis）。
 * 进程内推送事件 {@code wsEventsByUser} 按方案第 3 节暂不持久化。</p>
 */
public class SyncEngine {
    private static final long MAX_CLOCK_DRIFT_MS = 5L * 60 * 1000;
    private static final long IDEMPOTENCY_TTL_MS = 5L * 60 * 1000;

    private final BookService bookService;
    private final DomainEventBus eventBus;
    private final ConflictResolver conflictResolver = new ConflictResolver();
    private final ProgressRepository progressRepo;
    private final AnnotationRepository annotationRepo;
    private final BookmarkRepository bookmarkRepo;
    private final SyncCursorRepository cursorRepo;
    private final IdempotencyStore idempotency;
    private final com.joyread.store.Repositories repo;

    private final Map<Long, ReentrantLock> userLocks = new ConcurrentHashMap<>();
    // 记录最近推送的跨端事件，便于集成测试与 WS 模拟校验
    private final Map<Long, List<Map<String, Object>>> wsEventsByUser = new ConcurrentHashMap<>();

    public SyncEngine(Repositories repo, BookService bookService, DomainEventBus eventBus) {
        this.bookService = bookService;
        this.eventBus = eventBus;
        this.progressRepo = repo.progress;
        this.annotationRepo = repo.annotations;
        this.bookmarkRepo = repo.bookmarks;
        this.cursorRepo = repo.syncCursor;
        this.idempotency = repo.idempotency;
        this.repo = repo;
    }

    /** 校验统一 Locator 锚点格式（EPUB CFI / PDF 页码比例 / TXT 偏移） */
    public static boolean isValidLocator(String locator) {
        if (locator == null || locator.isBlank()) return false;
        return locator.startsWith("epubcfi(") || locator.startsWith("pdf:p=") || locator.startsWith("txt:c=");
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> push(long userId, Map<String, Object> req) {
        String clientRequestId = JsonUtil.str(req, "clientRequestId", "").trim();
        String deviceId = JsonUtil.str(req, "deviceId", "unknown");

        ReentrantLock lock = userLocks.computeIfAbsent(userId, k -> new ReentrantLock());
        lock.lock();
        try {
            long now = System.currentTimeMillis();
            // 加锁后原子校验幂等缓存，杜绝并发重放执行两次
            if (!clientRequestId.isBlank()) {
                Optional<Map<String, Object>> cached = idempotency.find(userId, clientRequestId);
                if (cached.isPresent()) {
                    return cached.get();
                }
            }

            List<DomainEventBus.ProgressUpdatedEvent> pendingEvents = new ArrayList<>();
            // 整批变更在同一个数据库事务内完成：进度 / 批注 / 变更日志 / 游标 要么全写、要么全滚
            Map<String, Object> res = repo.transactions.inTx(
                    () -> applyPushBatch(userId, req, now, pendingEvents));

            if (!clientRequestId.isBlank()) {
                idempotency.put(userId, clientRequestId, res, IDEMPOTENCY_TTL_MS);
            }

            // 事务提交后再对外广播（避免回滚后误发事件 / 提前解锁徽章）
            pendingEvents.forEach(eventBus::publish);
            long latestCursor = ((Number) res.get("newCursor")).longValue();
            Map<String, Object> wsEvt = new LinkedHashMap<>();
            wsEvt.put("type", "SYNC_AVAILABLE");
            wsEvt.put("latestCursor", latestCursor);
            wsEvt.put("sourceDeviceId", deviceId);
            List<Map<String, Object>> wsList = wsEventsByUser.computeIfAbsent(userId, k -> Collections.synchronizedList(new ArrayList<>()));
            synchronized (wsList) {
                wsList.add(wsEvt);
                if (wsList.size() > 200) {
                    wsList.subList(0, wsList.size() - 200).clear();
                }
            }
            eventBus.publish(new DomainEventBus.EntityChangedEvent(userId, latestCursor, "SYNC_BATCH", deviceId));
            return res;
        } finally {
            lock.unlock();
        }
    }

    /**
     * 事务内的单批合并逻辑（对应方案 5.2）：锁住用户游标行 → 逐条 seq+1 合并 → 写变更日志 → 回写游标。
     */
    @SuppressWarnings("unchecked")
    private Map<String, Object> applyPushBatch(long userId, Map<String, Object> req, long now,
                                               List<DomainEventBus.ProgressUpdatedEvent> pendingEvents) {
        // 预校验整批数据合法性，确保批量原子性（任一项非法则整批拒绝、不留半脏状态）
        List<Map<String, Object>> validatedProgress = new ArrayList<>();
        Object progObj = req.get("progressUpdates");
        if (progObj instanceof List<?> list) {
            for (Object item : list) {
                if (!(item instanceof Map<?, ?> rawMap)) continue;
                Map<String, Object> m = (Map<String, Object>) rawMap;
                String locator = JsonUtil.str(m, "locator", "");
                if (!isValidLocator(locator)) {
                    throw new BizException(ErrorCode.BAD_REQUEST, "非法定位锚点格式: " + locator);
                }
                validatedProgress.add(m);
            }
        }

        List<Map<String, Object>> validatedAnnotations = new ArrayList<>();
        List<String> resolvedUuids = new ArrayList<>();
        Object annoObj = req.get("annotationChanges");
        if (annoObj instanceof List<?> list) {
            for (Object item : list) {
                if (!(item instanceof Map<?, ?> rawMap)) continue;
                Map<String, Object> m = (Map<String, Object>) rawMap;
                String uuid = JsonUtil.str(m, "uuid", "").trim();
                if (uuid.isEmpty()) {
                    uuid = UUID.randomUUID().toString();
                }
                Annotation existing = annotationRepo.findByUuid(uuid).orElse(null);
                if (existing != null && existing.getUserId() != userId) {
                    throw new BizException(ErrorCode.FORBIDDEN, "禁止越权修改他人批注");
                }
                validatedAnnotations.add(m);
                resolvedUuids.add(uuid);
            }
        }

        List<Map<String, Object>> conflicts = new ArrayList<>();
        List<Map<String, Object>> divergences = new ArrayList<>();

        // 行锁读取用户游标：同一用户的并发 push 在此串行化（JDBC 为 SELECT ... FOR UPDATE）
        long seq = cursorRepo.lockAndRead(userId);

        // 1. 应用阅读进度更新
        for (Map<String, Object> m : validatedProgress) {
            long bookId = JsonUtil.longVal(m, "bookId", 0L);
            String locator = JsonUtil.str(m, "locator", "");
            double pct = JsonUtil.doubleVal(m, "progressPercent", 0.0);
            int chap = JsonUtil.intVal(m, "currentChapterIndex", 1);
            String plat = JsonUtil.str(m, "devicePlatform", "WEB");
            long cliTs = sanitizeClientTimestamp(JsonUtil.longVal(m, "clientUpdatedAt", now), now);

            ReadingProgress current = progressRepo.find(userId, bookId).orElse(null);
            boolean willApply = (current == null || cliTs >= current.getClientUpdatedAt());
            long ver = willApply ? ++seq : current.getSyncVersion();
            ReadingProgress incoming = new ReadingProgress(userId, bookId, locator, pct, chap, plat, ver, cliTs);
            ConflictResolver.ProgressMergeResult mr = conflictResolver.resolveProgress(current, incoming, ver);
            progressRepo.upsert(mr.merged());

            if (mr.incomingApplied()) {
                cursorRepo.recordChange(userId, ver, "PROGRESS", String.valueOf(bookId));
                double appliedPct = mr.merged().getProgressPercent();
                int appliedChap = mr.merged().getCurrentChapterIndex();
                // 自动流转书架阅读状态 (BR-28)
                UserBookshelf shelf = bookService.getShelfItem(userId, bookId);
                if (shelf != null) {
                    shelf.setLastReadAt(now);
                    if (appliedPct >= 98.0) shelf.setReadStatus(UserBookshelf.ReadStatus.FINISHED);
                    else if (appliedPct > 1.0 && shelf.getReadStatus() == UserBookshelf.ReadStatus.WANT) {
                        shelf.setReadStatus(UserBookshelf.ReadStatus.READING);
                    }
                    bookService.persistShelf(shelf);
                }
                pendingEvents.add(new DomainEventBus.ProgressUpdatedEvent(userId, bookId, appliedChap, appliedPct, plat));
            }

            if (mr.hasDivergence()) {
                Map<String, Object> div = new LinkedHashMap<>();
                div.put("bookId", bookId);
                div.put("remoteLocator", mr.remoteLocatorHint());
                divergences.add(div);
            }
        }

        // 2. 应用划线与批注变更
        for (int i = 0; i < validatedAnnotations.size(); i++) {
            Map<String, Object> m = validatedAnnotations.get(i);
            String uuid = resolvedUuids.get(i);
            long bookId = JsonUtil.longVal(m, "bookId", 0L);
            String type = JsonUtil.str(m, "type", "HIGHLIGHT");
            int chap = JsonUtil.intVal(m, "chapterIndex", 1);
            String locRange = JsonUtil.str(m, "locatorRange", "epubcfi(/6/4!/4/2,/1:0,/1:10)");
            String quote = JsonUtil.str(m, "quoteText", "");
            String note = JsonUtil.str(m, "noteContent", "");
            String color = JsonUtil.str(m, "color", "YELLOW");
            boolean deleted = "DELETE".equalsIgnoreCase(JsonUtil.str(m, "action", "UPSERT"))
                    || JsonUtil.boolVal(m, "deleted", false);
            long baseVer = JsonUtil.longVal(m, "baseVersion", 0L);
            long cliTs = sanitizeClientTimestamp(JsonUtil.longVal(m, "clientUpdatedAt", now), now);

            Annotation existing = annotationRepo.findByUuid(uuid).orElse(null);
            long ver = ++seq;
            Annotation incoming = new Annotation(uuid, userId, bookId, type, chap, locRange, quote, note, color, ver, cliTs);
            incoming.setDeleted(deleted);
            if (m.get("tags") instanceof List<?> rawTags) {
                incoming.setTags(rawTags.stream().map(String::valueOf).toList());
            }

            ConflictResolver.AnnotationMergeResult ar = conflictResolver.resolveAnnotation(existing, incoming, baseVer, ver);
            annotationRepo.upsert(ar.merged());
            cursorRepo.recordChange(userId, ver, "ANNOTATION", uuid);
            if (ar.conflictArchived()) {
                Map<String, Object> c = new LinkedHashMap<>();
                c.put("uuid", uuid);
                c.put("resolvedVersion", ar.merged().getSyncVersion());
                c.put("backupCount", ar.merged().getConflictBackups().size());
                conflicts.add(c);
            }
        }

        // 3. 回写用户游标（事务提交后 newCursor 才对外可见）
        cursorRepo.update(userId, seq);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("newCursor", seq);
        res.put("serverTime", now);
        res.put("conflicts", conflicts);
        res.put("progressDivergences", divergences);
        return res;
    }

    public Map<String, Object> pull(long userId, long cursor) {
        ReentrantLock lock = userLocks.computeIfAbsent(userId, k -> new ReentrantLock());
        lock.lock();
        try {
            List<Map<String, Object>> progs = progressRepo.listByUserSince(userId, cursor).stream()
                    .map(ReadingProgress::toMap)
                    .toList();
            List<Map<String, Object>> annos = annotationRepo.listByUserSince(userId, cursor).stream()
                    .map(Annotation::toMap)
                    .toList();
            Map<String, Object> res = new LinkedHashMap<>();
            res.put("latestCursor", getCurrentSeq(userId));
            res.put("progressUpdates", progs);
            res.put("annotations", annos);
            return res;
        } finally {
            lock.unlock();
        }
    }

    /** FR-03-5 & FR-03-6: 跨天 72h 前情回顾卡片与基于个人读速的剩余分钟数估算 */
    public Map<String, Object> getPreviouslyOnRecapAndEta(long userId, long bookId, int avgReadingCpm, long simulatedIdleHours) {
        List<BookChapter> chapters = bookService.getChapters(userId, bookId);
        ReadingProgress prog = getProgress(userId, bookId);
        int curChap = prog == null ? 1 : prog.getCurrentChapterIndex();
        double pct = prog == null ? 0.0 : prog.getProgressPercent();

        boolean showRecap = simulatedIdleHours >= 72 && curChap >= 2;
        List<String> recapPoints = new ArrayList<>();
        if (showRecap) {
            for (BookChapter ch : chapters) {
                if (ch.getChapterIndex() < curChap && ch.getChapterIndex() >= Math.max(1, curChap - 2)) {
                    String pt = (ch.getSummaryCache() != null && !ch.getSummaryCache().isBlank())
                            ? ch.getSummaryCache()
                            : ch.getPlainTextExcerpt().substring(0, Math.min(60, ch.getPlainTextExcerpt().length()));
                    recapPoints.add(ch.getTitle() + "：" + pt);
                }
            }
        }
        int totalWords = chapters.stream().mapToInt(BookChapter::getWordCount).sum();
        int remainWords = (int) Math.round(totalWords * (100.0 - pct) / 100.0);
        int safeCpm = Math.max(100, avgReadingCpm);
        int bookRemainMin = Math.max(1, (int) Math.ceil(remainWords / (double) safeCpm));
        int chapWords = chapters.stream().filter(c -> c.getChapterIndex() == curChap)
                .mapToInt(BookChapter::getWordCount).findFirst().orElse(1500);
        int chapRemainMin = Math.max(1, (int) Math.ceil(chapWords / (double) safeCpm));

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("bookId", bookId);
        res.put("currentChapterIndex", curChap);
        res.put("showRecap", showRecap);
        res.put("recapPoints", recapPoints);
        res.put("chapterRemainMinutes", chapRemainMin);
        res.put("bookRemainMinutes", bookRemainMin);
        return res;
    }

    public ReadingProgress getProgress(long userId, long bookId) {
        return progressRepo.find(userId, bookId).orElse(null);
    }

    public int getCurrentChapter(long userId, long bookId) {
        ReadingProgress p = getProgress(userId, bookId);
        return p == null ? 0 : p.getCurrentChapterIndex();
    }

    public List<Annotation> listUserAnnotations(long userId, Long bookIdFilter) {
        return annotationRepo.listByUser(userId, bookIdFilter, false).stream()
                .sorted(Comparator.comparingInt(Annotation::getChapterIndex))
                .toList();
    }

    public Annotation getAnnotation(String uuid) {
        return annotationRepo.findByUuid(uuid).orElse(null);
    }

    /** 体验增强：查询离线冲突归档的历史批注副本（供用户可视化对比） */
    public Map<String, Object> listAnnotationConflicts(long userId, String uuid) {
        Annotation a = annotationRepo.findByUuid(uuid).orElse(null);
        if (a == null || a.getUserId() != userId) {
            throw new BizException(ErrorCode.ENTITY_NOT_FOUND, "批注不存在或无权访问");
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("uuid", a.getUuid());
        res.put("currentNoteContent", a.getNoteContent());
        res.put("syncVersion", a.getSyncVersion());
        res.put("conflictBackups", a.getConflictBackups());
        return res;
    }

    /** 体验增强：从冲突归档中一键恢复指定历史批注版本，同时自动保留当前版本防误操作 */
    public Annotation restoreAnnotationConflict(long userId, String uuid, int backupIndex) {
        ReentrantLock lock = userLocks.computeIfAbsent(userId, k -> new ReentrantLock());
        lock.lock();
        try {
            return repo.transactions.inTx(() -> restoreInTx(userId, uuid, backupIndex));
        } finally {
            lock.unlock();
        }
    }

    /** 冲突副本恢复同样走事务：批注写入与游标推进必须同生共死。 */
    private Annotation restoreInTx(long userId, String uuid, int backupIndex) {
        Annotation a = annotationRepo.findByUuid(uuid).orElse(null);
        if (a == null || a.getUserId() != userId) {
            throw new BizException(ErrorCode.ENTITY_NOT_FOUND, "批注不存在或无权访问");
        }
        List<Map<String, Object>> backups = a.getConflictBackups();
        if (backupIndex < 0 || backupIndex >= backups.size()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "无效的历史冲突版本索引: " + backupIndex);
        }
        String targetContent = String.valueOf(backups.get(backupIndex).getOrDefault("noteContent", ""));
        String previousContent = a.getNoteContent();
        if (!Objects.equals(previousContent, targetContent)) {
            long ver = cursorRepo.lockAndRead(userId) + 1;
            a.addConflictBackup(previousContent, a.getClientUpdatedAt());
            a.setNoteContent(targetContent);
            a.setClientUpdatedAt(System.currentTimeMillis());
            a.setSyncVersion(ver);
            annotationRepo.upsert(a);
            cursorRepo.update(userId, ver);
            cursorRepo.recordChange(userId, ver, "ANNOTATION", uuid);
        }
        return a;
    }

    public List<Map<String, Object>> getWsEvents(long userId) {
        List<Map<String, Object>> list = wsEventsByUser.get(userId);
        if (list == null) return List.of();
        synchronized (list) {
            return new ArrayList<>(list);
        }
    }

    /** FR-03 体验增强：跨端精准书签管理（支持按统一锚点去重、附带备注与快速跳转） */
    public Map<String, Object> addBookmark(long userId, long bookId, int chapterIndex, String locator, String label) {
        if (!isValidLocator(locator)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "非法书签锚点格式: " + locator);
        }
        Optional<Bookmark> existing = bookmarkRepo.findByLocator(userId, bookId, locator);
        long now = System.currentTimeMillis();
        if (existing.isPresent()) {
            Bookmark bm = existing.get();
            bm.setLabel(label == null || label.isBlank() ? bm.getLabel() : label.trim());
            bm.touch(now);
            bookmarkRepo.update(bm);
            return bm.toMap();
        }
        Bookmark created = new Bookmark(0L, userId, bookId,
                Math.max(1, chapterIndex), locator,
                (label == null || label.isBlank()) ? ("第 " + Math.max(1, chapterIndex) + " 章书签") : label.trim(),
                now, now);
        bookmarkRepo.insert(created);
        return created.toMap();
    }

    public List<Map<String, Object>> listBookmarks(long userId, long bookId) {
        return bookmarkRepo.listByUserAndBook(userId, bookId).stream().map(Bookmark::toMap).toList();
    }

    public boolean removeBookmark(long userId, long bookId, long bookmarkId) {
        return bookmarkRepo.deleteById(userId, bookId, bookmarkId);
    }

    private long getCurrentSeq(long userId) {
        return cursorRepo.current(userId);
    }

    private long sanitizeClientTimestamp(long clientTs, long serverNow) {
        if (clientTs <= 0 || Math.abs(serverNow - clientTs) > MAX_CLOCK_DRIFT_MS) {
            return serverNow;
        }
        return clientTs;
    }
}
