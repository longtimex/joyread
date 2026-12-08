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

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 跨端增量同步引擎（FR-03 / FR-07，严格对齐 SDS 图 3.4.2-A 算法）：
 * - 用户级同步锁 + 5 分钟 clientRequestId 幂等缓存 + 时钟漂移校正 + 递增游标 Pull/Push
 */
public class SyncEngine {
    private static final long MAX_CLOCK_DRIFT_MS = 5L * 60 * 1000;
    private static final long IDEMPOTENCY_TTL_MS = 5L * 60 * 1000;

    private final BookService bookService;
    private final DomainEventBus eventBus;
    private final ConflictResolver conflictResolver = new ConflictResolver();

    private final Map<Long, ReentrantLock> userLocks = new ConcurrentHashMap<>();
    private final Map<Long, AtomicLong> userSyncSeq = new ConcurrentHashMap<>();
    private final Map<String, CachedResponse> idempotencyCache = new ConcurrentHashMap<>();

    // key: userId + ":" + bookId
    private final Map<String, ReadingProgress> progressStore = new ConcurrentHashMap<>();
    // key: annotation uuid
    private final Map<String, Annotation> annotationStore = new ConcurrentHashMap<>();
    // key: userId + ":" + bookId -> 跨端书签列表
    private final Map<String, List<Map<String, Object>>> bookmarkStore = new ConcurrentHashMap<>();
    private final AtomicLong bookmarkIdGen = new AtomicLong(1);
    // 记录最近推送的跨端事件，便于集成测试与 WS 模拟校验
    private final Map<Long, List<Map<String, Object>>> wsEventsByUser = new ConcurrentHashMap<>();

    private record CachedResponse(Map<String, Object> body, long expiresAt) {}

    public SyncEngine(BookService bookService, DomainEventBus eventBus) {
        this.bookService = bookService;
        this.eventBus = eventBus;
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
                CachedResponse cached = idempotencyCache.get(userId + ":" + clientRequestId);
                if (cached != null && cached.expiresAt() > now) {
                    return cached.body();
                }
            }
            if (idempotencyCache.size() > 1000) {
                idempotencyCache.entrySet().removeIf(e -> e.getValue().expiresAt() <= now);
            }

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
                    Annotation existing = annotationStore.get(uuid);
                    if (existing != null && existing.getUserId() != userId) {
                        throw new BizException(ErrorCode.FORBIDDEN, "禁止越权修改他人批注");
                    }
                    validatedAnnotations.add(m);
                    resolvedUuids.add(uuid);
                }
            }

            List<Map<String, Object>> conflicts = new ArrayList<>();
            List<Map<String, Object>> divergences = new ArrayList<>();

            // 1. 应用阅读进度更新
            for (Map<String, Object> m : validatedProgress) {
                long bookId = JsonUtil.longVal(m, "bookId", 0L);
                String locator = JsonUtil.str(m, "locator", "");
                double pct = JsonUtil.doubleVal(m, "progressPercent", 0.0);
                int chap = JsonUtil.intVal(m, "currentChapterIndex", 1);
                String plat = JsonUtil.str(m, "devicePlatform", "WEB");
                long cliTs = sanitizeClientTimestamp(JsonUtil.longVal(m, "clientUpdatedAt", now), now);

                String key = progressKey(userId, bookId);
                ReadingProgress current = progressStore.get(key);
                boolean willApply = (current == null || cliTs >= current.getClientUpdatedAt());
                long ver = willApply ? nextUserSeq(userId) : current.getSyncVersion();
                ReadingProgress incoming = new ReadingProgress(userId, bookId, locator, pct, chap, plat, ver, cliTs);
                ConflictResolver.ProgressMergeResult mr = conflictResolver.resolveProgress(current, incoming, ver);
                progressStore.put(key, mr.merged());

                if (mr.incomingApplied()) {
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
                    }
                    eventBus.publish(new DomainEventBus.ProgressUpdatedEvent(userId, bookId, appliedChap, appliedPct, plat));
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

                Annotation existing = annotationStore.get(uuid);
                long ver = nextUserSeq(userId);
                Annotation incoming = new Annotation(uuid, userId, bookId, type, chap, locRange, quote, note, color, ver, cliTs);
                incoming.setDeleted(deleted);
                if (m.get("tags") instanceof List<?> rawTags) {
                    incoming.setTags(rawTags.stream().map(String::valueOf).toList());
                }

                ConflictResolver.AnnotationMergeResult ar = conflictResolver.resolveAnnotation(existing, incoming, baseVer, ver);
                annotationStore.put(uuid, ar.merged());
                if (ar.conflictArchived()) {
                    Map<String, Object> c = new LinkedHashMap<>();
                    c.put("uuid", uuid);
                    c.put("resolvedVersion", ar.merged().getSyncVersion());
                    c.put("backupCount", ar.merged().getConflictBackups().size());
                    conflicts.add(c);
                }
            }

            long latestCursor = getCurrentSeq(userId);
            Map<String, Object> res = new LinkedHashMap<>();
            res.put("newCursor", latestCursor);
            res.put("serverTime", now);
            res.put("conflicts", conflicts);
            res.put("progressDivergences", divergences);

            if (!clientRequestId.isBlank()) {
                idempotencyCache.put(userId + ":" + clientRequestId, new CachedResponse(res, now + IDEMPOTENCY_TTL_MS));
            }

            // 模拟 STOMP 向其他在线端广播 SYNC_AVAILABLE 事件（上限保留最近 200 条）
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

    public Map<String, Object> pull(long userId, long cursor) {
        ReentrantLock lock = userLocks.computeIfAbsent(userId, k -> new ReentrantLock());
        lock.lock();
        try {
            List<Map<String, Object>> progs = progressStore.values().stream()
                    .filter(p -> p.getUserId() == userId && p.getSyncVersion() > cursor)
                    .map(ReadingProgress::toMap)
                    .toList();
            List<Map<String, Object>> annos = annotationStore.values().stream()
                    .filter(a -> a.getUserId() == userId && a.getSyncVersion() > cursor)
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
        return progressStore.get(progressKey(userId, bookId));
    }

    public int getCurrentChapter(long userId, long bookId) {
        ReadingProgress p = getProgress(userId, bookId);
        return p == null ? 0 : p.getCurrentChapterIndex();
    }

    public List<Annotation> listUserAnnotations(long userId, Long bookIdFilter) {
        return annotationStore.values().stream()
                .filter(a -> a.getUserId() == userId && !a.isDeleted())
                .filter(a -> bookIdFilter == null || a.getBookId() == bookIdFilter)
                .sorted(Comparator.comparingInt(Annotation::getChapterIndex))
                .toList();
    }

    public Annotation getAnnotation(String uuid) {
        return annotationStore.get(uuid);
    }

    /** 体验增强：查询离线冲突归档的历史批注副本（供用户可视化对比） */
    public Map<String, Object> listAnnotationConflicts(long userId, String uuid) {
        Annotation a = annotationStore.get(uuid);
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
            Annotation a = annotationStore.get(uuid);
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
                a.addConflictBackup(previousContent, a.getClientUpdatedAt());
                a.setNoteContent(targetContent);
                a.setClientUpdatedAt(System.currentTimeMillis());
                a.setSyncVersion(nextUserSeq(userId));
            }
            return a;
        } finally {
            lock.unlock();
        }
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
        String key = progressKey(userId, bookId);
        List<Map<String, Object>> list = bookmarkStore.computeIfAbsent(key, k -> new CopyOnWriteArrayList<>());
        synchronized (list) {
            for (int i = 0; i < list.size(); i++) {
                Map<String, Object> bm = list.get(i);
                if (locator.equals(bm.get("locator"))) {
                    Map<String, Object> updated = new LinkedHashMap<>(bm);
                    updated.put("label", label == null || label.isBlank() ? bm.get("label") : label.trim());
                    updated.put("updatedAt", System.currentTimeMillis());
                    list.set(i, updated);
                    return updated;
                }
            }
            Map<String, Object> created = new LinkedHashMap<>();
            created.put("id", bookmarkIdGen.incrementAndGet());
            created.put("bookId", bookId);
            created.put("chapterIndex", Math.max(1, chapterIndex));
            created.put("locator", locator);
            created.put("label", (label == null || label.isBlank()) ? ("第 " + Math.max(1, chapterIndex) + " 章书签") : label.trim());
            created.put("createdAt", System.currentTimeMillis());
            list.add(created);
            return created;
        }
    }

    public List<Map<String, Object>> listBookmarks(long userId, long bookId) {
        return new ArrayList<>(bookmarkStore.getOrDefault(progressKey(userId, bookId), List.of()));
    }

    public boolean removeBookmark(long userId, long bookId, long bookmarkId) {
        List<Map<String, Object>> list = bookmarkStore.get(progressKey(userId, bookId));
        if (list == null) return false;
        return list.removeIf(bm -> ((Number) bm.get("id")).longValue() == bookmarkId);
    }

    private long nextUserSeq(long userId) {
        return userSyncSeq.computeIfAbsent(userId, k -> new AtomicLong(0)).incrementAndGet();
    }

    private long getCurrentSeq(long userId) {
        AtomicLong seq = userSyncSeq.get(userId);
        return seq == null ? 0L : seq.get();
    }

    private long sanitizeClientTimestamp(long clientTs, long serverNow) {
        if (clientTs <= 0 || Math.abs(serverNow - clientTs) > MAX_CLOCK_DRIFT_MS) {
            return serverNow;
        }
        return clientTs;
    }

    private static String progressKey(long userId, long bookId) {
        return userId + ":" + bookId;
    }
}
