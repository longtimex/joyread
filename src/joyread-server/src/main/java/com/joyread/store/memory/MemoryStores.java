package com.joyread.store.memory;

import com.joyread.common.BizException;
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
import com.joyread.store.AnnotationRepository;
import com.joyread.store.AiSessionRepository;
import com.joyread.store.AuditLogRepository;
import com.joyread.store.BadgeRepository;
import com.joyread.store.BookRepository;
import com.joyread.store.Bookmark;
import com.joyread.store.BookmarkRepository;
import com.joyread.store.ChapterRepository;
import com.joyread.store.ClubPostRepository;
import com.joyread.store.ClubRepository;
import com.joyread.store.DailyNewCounterRepository;
import com.joyread.store.DailyStat;
import com.joyread.store.DailyStatRepository;
import com.joyread.store.DeviceRepository;
import com.joyread.store.IdempotencyStore;
import com.joyread.store.LoginAttemptStore;
import com.joyread.store.ProgressRepository;
import com.joyread.store.ObjectStorage;
import com.joyread.store.QuotaStore;
import com.joyread.store.Repositories;
import com.joyread.store.ReviewCardRepository;
import com.joyread.store.ReviewLog;
import com.joyread.store.ReviewLogRepository;
import com.joyread.store.ShelfRepository;
import com.joyread.store.SyncCursorRepository;
import com.joyread.store.TokenBlacklist;
import com.joyread.store.UserRepository;

import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 内存版仓储集合：把原先散落在各 Service 里的 Map 结构集中到仓储层，
 * 行为与改造前逐项等价，作为开发、单元测试与契约测试的默认装配。
 *
 * <p>注意：内存实现返回的是集合里的「活对象」，因此 {@code update()} 多为空操作；
 * JDBC 实现返回行快照，服务层必须显式 update —— 这正是服务层统一补 update 调用的原因。</p>
 */
public final class MemoryStores {

    private MemoryStores() {
    }

    public static Repositories create() {
        return new Repositories(
                new InMemoryUserRepository(),
                new InMemoryDeviceRepository(),
                new InMemoryBookRepository(),
                new InMemoryChapterRepository(),
                new InMemoryShelfRepository(),
                new InMemoryProgressRepository(),
                new InMemoryAnnotationRepository(),
                new InMemoryBookmarkRepository(),
                new InMemorySyncCursorRepository(),
                new InMemoryReviewCardRepository(),
                new InMemoryReviewLogRepository(),
                new InMemoryDailyNewCounterRepository(),
                new InMemoryClubRepository(),
                new InMemoryClubPostRepository(),
                new InMemoryDailyStatRepository(),
                new InMemoryBadgeRepository(),
                new InMemoryAiSessionRepository(),
                new InMemoryAuditLogRepository(),
                new InMemoryTokenBlacklist(),
                new InMemoryLoginAttemptStore(),
                new InMemoryIdempotencyStore(),
                new InMemoryQuotaStore()
        );
    }

    /** 生产 JDBC 装配时，四类「Redis 型」临时数据仍先落到内存，待 P3 换 Redis 实现。 */
    public static TokenBlacklist tokenBlacklist() { return new InMemoryTokenBlacklist(); }

    public static LoginAttemptStore loginAttemptStore() { return new InMemoryLoginAttemptStore(); }

    public static IdempotencyStore idempotencyStore() { return new InMemoryIdempotencyStore(); }

    public static QuotaStore quotaStore() { return new InMemoryQuotaStore(); }

    public static DailyNewCounterRepository dailyNewCounter() { return new InMemoryDailyNewCounterRepository(); }

    /** 开发/测试用对象存储：进程内保存书籍原文件。 */
    public static ObjectStorage objectStorage() {
        return new InMemoryObjectStorage();
    }

    static final class InMemoryObjectStorage implements ObjectStorage {
        private final java.util.Map<String, byte[]> files = new ConcurrentHashMap<>();

        @Override
        public void put(String objectKey, byte[] data, String contentType) {
            files.put(objectKey, data.clone());
        }

        @Override
        public byte[] get(String objectKey) {
            byte[] data = files.get(objectKey);
            if (data == null) {
                throw new com.joyread.common.BizException(com.joyread.common.ErrorCode.ENTITY_NOT_FOUND,
                        "对象不存在: " + objectKey);
            }
            return data.clone();
        }

        @Override
        public boolean exists(String objectKey) {
            return files.containsKey(objectKey);
        }

        @Override
        public String presignedPutUrl(String objectKey, java.time.Duration ttl) {
            return "memory://" + objectKey;
        }

        @Override
        public String backend() {
            return "memory";
        }
    }

    // ------------------------------------------------------------------ 用户 / 设备

    static final class InMemoryUserRepository implements UserRepository {
        private final Map<Long, User> byId = new ConcurrentHashMap<>();
        private final Map<String, User> byEmail = new ConcurrentHashMap<>();
        private final AtomicLong ids = new AtomicLong(100);

        @Override
        public Optional<User> findById(long id) {
            return Optional.ofNullable(byId.get(id));
        }

        @Override
        public Optional<User> findByEmail(String emailLower) {
            return Optional.ofNullable(byEmail.get(emailLower));
        }

        @Override
        public boolean existsByEmail(String emailLower) {
            return byEmail.containsKey(emailLower);
        }

        @Override
        public boolean insert(User user) {
            if (user.getId() <= 0) {
                user.assignId(ids.incrementAndGet());
            } else {
                ids.accumulateAndGet(user.getId(), Math::max);
            }
            if (byEmail.putIfAbsent(user.getEmail(), user) != null) {
                return false;
            }
            byId.put(user.getId(), user);
            return true;
        }

        @Override
        public void update(User user) {
            // 内存模式下服务持有同一对象引用，无需回写
            byId.put(user.getId(), user);
            byEmail.put(user.getEmail(), user);
        }

        @Override
        public List<User> findAll() {
            return new ArrayList<>(byId.values());
        }

        @Override
        public long count() {
            return byId.size();
        }

        @Override
        public void lockForUpdate(long userId) {
            // 内存模式没有行锁语义，并发保护由服务层 synchronized 承担
        }
    }

    static final class InMemoryDeviceRepository implements DeviceRepository {
        private final Map<Long, List<UserDevice>> byUser = new ConcurrentHashMap<>();
        private final AtomicLong ids = new AtomicLong(1);

        @Override
        public List<UserDevice> listByUser(long userId) {
            List<UserDevice> list = byUser.get(userId);
            if (list == null) {
                return List.of();
            }
            synchronized (list) {
                return new ArrayList<>(list);
            }
        }

        @Override
        public Optional<UserDevice> findByDeviceId(long userId, String deviceId) {
            List<UserDevice> list = byUser.get(userId);
            if (list == null) {
                return Optional.empty();
            }
            synchronized (list) {
                return list.stream().filter(d -> d.getDeviceId().equals(deviceId)).findFirst();
            }
        }

        @Override
        public Optional<UserDevice> findById(long id) {
            for (List<UserDevice> list : byUser.values()) {
                synchronized (list) {
                    for (UserDevice d : list) {
                        if (d.getId() == id) {
                            return Optional.of(d);
                        }
                    }
                }
            }
            return Optional.empty();
        }

        @Override
        public void insert(UserDevice device) {
            if (device.getId() <= 0) {
                device.assignId(ids.incrementAndGet());
            } else {
                ids.accumulateAndGet(device.getId(), Math::max);
            }
            List<UserDevice> list = byUser.computeIfAbsent(device.getUserId(), k -> new ArrayList<>());
            synchronized (list) {
                list.add(device);
            }
        }

        @Override
        public void update(UserDevice device) {
            List<UserDevice> list = byUser.computeIfAbsent(device.getUserId(), k -> new ArrayList<>());
            synchronized (list) {
                for (int i = 0; i < list.size(); i++) {
                    if (list.get(i).getId() == device.getId()) {
                        list.set(i, device);
                        return;
                    }
                }
                list.add(device);
            }
        }

        @Override
        public List<UserDevice> listActiveByUser(long userId) {
            return listByUser(userId).stream().filter(d -> !d.isRevoked()).toList();
        }
    }

    // ------------------------------------------------------------------ 书籍 / 章节 / 书架

    static final class InMemoryBookRepository implements BookRepository {
        private final Map<Long, Book> byId = new ConcurrentHashMap<>();
        private final Map<String, Book> byHash = new ConcurrentHashMap<>();
        private final AtomicLong ids = new AtomicLong(2000);

        @Override
        public Optional<Book> findById(long id) {
            return Optional.ofNullable(byId.get(id));
        }

        @Override
        public Optional<Book> findByFileHash(String fileHash) {
            return Optional.ofNullable(byHash.get(fileHash));
        }

        @Override
        public void insert(Book book) {
            if (book.getId() <= 0) {
                book.assignId(ids.incrementAndGet());
            } else {
                ids.accumulateAndGet(book.getId(), Math::max);
            }
            byId.put(book.getId(), book);
            if (book.getFileHash() != null && !book.getFileHash().isBlank()) {
                byHash.putIfAbsent(book.getFileHash(), book);
            }
        }

        @Override
        public void update(Book book) {
            byId.put(book.getId(), book);
            if (book.getFileHash() != null && !book.getFileHash().isBlank()) {
                byHash.put(book.getFileHash(), book);
            }
        }

        @Override
        public List<Book> findAll() {
            return new ArrayList<>(byId.values());
        }

        @Override
        public List<Book> findReadyPublicSamples() {
            return byId.values().stream()
                    .filter(b -> b.isPublicSample() && b.getParseStatus() == Book.ParseStatus.READY)
                    .toList();
        }

        @Override
        public boolean markParsingIfUploading(long bookId) {
            Book book = byId.get(bookId);
            if (book == null) {
                return false;
            }
            synchronized (book) {
                if (book.getParseStatus() != Book.ParseStatus.UPLOADING) {
                    return false;
                }
                book.setParseStatus(Book.ParseStatus.PARSING);
                return true;
            }
        }
    }

    static final class InMemoryChapterRepository implements ChapterRepository {
        private final Map<Long, List<BookChapter>> byBook = new ConcurrentHashMap<>();
        private final AtomicLong ids = new AtomicLong(1);

        @Override
        public List<BookChapter> listByBook(long bookId) {
            List<BookChapter> list = byBook.get(bookId);
            return list == null ? List.of() : new ArrayList<>(list);
        }

        @Override
        public void replaceBookChapters(long bookId, List<BookChapter> chapters) {
            for (BookChapter ch : chapters) {
                if (ch.getId() <= 0) {
                    ch.assignId(ids.incrementAndGet());
                } else {
                    ids.accumulateAndGet(ch.getId(), Math::max);
                }
            }
            byBook.put(bookId, new ArrayList<>(chapters));
        }

        @Override
        public void updateSummaryCache(BookChapter chapter) {
            // 内存模式下 Chapter 对象即集合内实例，setSummaryCache 已生效
            byBook.computeIfAbsent(chapter.getBookId(), k -> new ArrayList<>());
        }
    }

    static final class InMemoryShelfRepository implements ShelfRepository {
        private final Map<Long, List<UserBookshelf>> byUser = new ConcurrentHashMap<>();
        private final AtomicLong ids = new AtomicLong(1);

        @Override
        public List<UserBookshelf> listByUser(long userId, boolean includeDeleted) {
            List<UserBookshelf> list = byUser.get(userId);
            if (list == null) {
                return List.of();
            }
            synchronized (list) {
                return list.stream().filter(s -> includeDeleted == s.isDeleted()).toList();
            }
        }

        @Override
        public Optional<UserBookshelf> findByUserAndBook(long userId, long bookId) {
            List<UserBookshelf> list = byUser.get(userId);
            if (list == null) {
                return Optional.empty();
            }
            synchronized (list) {
                return list.stream().filter(s -> s.getBookId() == bookId).findFirst();
            }
        }

        @Override
        public void insert(UserBookshelf shelf) {
            if (shelf.getId() <= 0) {
                shelf.assignId(ids.incrementAndGet());
            } else {
                ids.accumulateAndGet(shelf.getId(), Math::max);
            }
            List<UserBookshelf> list = byUser.computeIfAbsent(shelf.getUserId(), k -> new ArrayList<>());
            synchronized (list) {
                list.add(shelf);
            }
        }

        @Override
        public void update(UserBookshelf shelf) {
            // 活对象，无需回写
        }
    }

    // ------------------------------------------------------------------ 同步：进度 / 批注 / 书签

    static final class InMemoryProgressRepository implements ProgressRepository {
        private final Map<String, ReadingProgress> store = new ConcurrentHashMap<>();

        @Override
        public Optional<ReadingProgress> find(long userId, long bookId) {
            return Optional.ofNullable(store.get(key(userId, bookId)));
        }

        @Override
        public void upsert(ReadingProgress progress) {
            store.put(key(progress.getUserId(), progress.getBookId()), progress);
        }

        @Override
        public List<ReadingProgress> listByUser(long userId) {
            return store.values().stream().filter(p -> p.getUserId() == userId).toList();
        }

        @Override
        public List<ReadingProgress> listByUserSince(long userId, long cursor) {
            return store.values().stream()
                    .filter(p -> p.getUserId() == userId && p.getSyncVersion() > cursor)
                    .toList();
        }

        private String key(long userId, long bookId) {
            return userId + ":" + bookId;
        }
    }

    static final class InMemoryAnnotationRepository implements AnnotationRepository {
        private final Map<String, Annotation> byUuid = new ConcurrentHashMap<>();

        @Override
        public Optional<Annotation> findByUuid(String uuid) {
            return Optional.ofNullable(byUuid.get(uuid));
        }

        @Override
        public void upsert(Annotation annotation) {
            byUuid.put(annotation.getUuid(), annotation);
        }

        @Override
        public List<Annotation> listByUser(long userId, Long bookIdFilter, boolean includeDeleted) {
            return byUuid.values().stream()
                    .filter(a -> a.getUserId() == userId)
                    .filter(a -> includeDeleted || !a.isDeleted())
                    .filter(a -> bookIdFilter == null || a.getBookId() == bookIdFilter)
                    .toList();
        }

        @Override
        public List<Annotation> listByUserSince(long userId, long cursor) {
            return byUuid.values().stream()
                    .filter(a -> a.getUserId() == userId && a.getSyncVersion() > cursor)
                    .toList();
        }
    }

    static final class InMemoryBookmarkRepository implements BookmarkRepository {
        private final Map<String, List<Bookmark>> store = new ConcurrentHashMap<>();
        private final AtomicLong ids = new AtomicLong(1);

        @Override
        public List<Bookmark> listByUserAndBook(long userId, long bookId) {
            List<Bookmark> list = store.get(key(userId, bookId));
            if (list == null) {
                return List.of();
            }
            synchronized (list) {
                return new ArrayList<>(list);
            }
        }

        @Override
        public Optional<Bookmark> findByLocator(long userId, long bookId, String locator) {
            for (Bookmark bm : listByUserAndBook(userId, bookId)) {
                if (locator.equals(bm.getLocator())) {
                    return Optional.of(bm);
                }
            }
            return Optional.empty();
        }

        @Override
        public void insert(Bookmark bookmark) {
            if (bookmark.getId() <= 0) {
                bookmark.assignId(ids.incrementAndGet());
            } else {
                ids.accumulateAndGet(bookmark.getId(), Math::max);
            }
            List<Bookmark> list = store.computeIfAbsent(key(bookmark.getUserId(), bookmark.getBookId()),
                    k -> new CopyOnWriteArrayList<>());
            list.add(bookmark);
        }

        @Override
        public void update(Bookmark bookmark) {
            // 活对象，无需回写
        }

        @Override
        public boolean deleteById(long userId, long bookId, long bookmarkId) {
            List<Bookmark> list = store.get(key(userId, bookId));
            if (list == null) {
                return false;
            }
            return list.removeIf(bm -> bm.getId() == bookmarkId);
        }

        private String key(long userId, long bookId) {
            return userId + ":" + bookId;
        }
    }

    static final class InMemorySyncCursorRepository implements SyncCursorRepository {
        private final Map<Long, AtomicLong> seq = new ConcurrentHashMap<>();
        private final List<Map<String, Object>> changes = Collections.synchronizedList(new ArrayList<>());

        @Override
        public long lockAndRead(long userId) {
            return current(userId);
        }

        @Override
        public void update(long userId, long newSeq) {
            seq.computeIfAbsent(userId, k -> new AtomicLong(0)).set(newSeq);
        }

        @Override
        public void recordChange(long userId, long syncVersion, String entityType, String entityKey) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("userId", userId);
            row.put("syncVersion", syncVersion);
            row.put("entityType", entityType);
            row.put("entityKey", entityKey);
            synchronized (changes) {
                changes.add(row);
                // 内存模式同样限制日志规模，避免长跑进程无限增长
                if (changes.size() > 20_000) {
                    changes.subList(0, changes.size() - 20_000).clear();
                }
            }
        }

        @Override
        public List<Map<String, Object>> listChanges(long userId) {
            synchronized (changes) {
                return changes.stream().filter(c -> ((Number) c.get("userId")).longValue() == userId).toList();
            }
        }

        @Override
        public int countChanges(long userId) {
            return listChanges(userId).size();
        }

        @Override
        public long next(long userId) {
            return seq.computeIfAbsent(userId, k -> new AtomicLong(0)).incrementAndGet();
        }

        @Override
        public long current(long userId) {
            AtomicLong v = seq.get(userId);
            return v == null ? 0L : v.get();
        }
    }

    // ------------------------------------------------------------------ 复习

    static final class InMemoryReviewCardRepository implements ReviewCardRepository {
        private final Map<String, ReviewCard> byUuid = new ConcurrentHashMap<>();

        @Override
        public Optional<ReviewCard> findByUuid(String uuid) {
            return Optional.ofNullable(byUuid.get(uuid));
        }

        @Override
        public void insert(ReviewCard card) {
            byUuid.put(card.getUuid(), card);
        }

        @Override
        public void update(ReviewCard card) {
            byUuid.put(card.getUuid(), card);
        }

        @Override
        public List<ReviewCard> listByUser(long userId) {
            return byUuid.values().stream().filter(c -> c.getUserId() == userId).toList();
        }

        @Override
        public List<ReviewCard> listDue(long userId, LocalDate today) {
            return byUuid.values().stream()
                    .filter(c -> c.getUserId() == userId && c.isDue(today))
                    .toList();
        }
    }

    static final class InMemoryReviewLogRepository implements ReviewLogRepository {
        private final List<ReviewLog> logs = Collections.synchronizedList(new ArrayList<>());

        @Override
        public void append(ReviewLog log) {
            logs.add(log);
        }

        @Override
        public List<ReviewLog> listByUser(long userId) {
            synchronized (logs) {
                return logs.stream().filter(l -> l.getUserId() == userId).toList();
            }
        }
    }

    static final class InMemoryDailyNewCounterRepository implements DailyNewCounterRepository {
        private final Map<String, Integer> counters = new ConcurrentHashMap<>();

        @Override
        public int get(long userId, LocalDate date) {
            return counters.getOrDefault(userId + ":" + date, 0);
        }

        @Override
        public int increment(long userId, LocalDate date) {
            return counters.merge(userId + ":" + date, 1, Integer::sum);
        }
    }

    // ------------------------------------------------------------------ 共读圈

    static final class InMemoryClubRepository implements ClubRepository {
        private final Map<Long, ReadingClub> byId = new ConcurrentHashMap<>();
        private final Map<String, ReadingClub> byCode = new ConcurrentHashMap<>();
        private final AtomicLong ids = new AtomicLong(500);

        @Override
        public Optional<ReadingClub> findById(long clubId) {
            return Optional.ofNullable(byId.get(clubId));
        }

        @Override
        public Optional<ReadingClub> findByInviteCode(String inviteCode) {
            return Optional.ofNullable(byCode.get(inviteCode));
        }

        @Override
        public void insert(ReadingClub club) {
            if (club.getId() <= 0) {
                club.assignId(ids.incrementAndGet());
            } else {
                ids.accumulateAndGet(club.getId(), Math::max);
            }
            byId.put(club.getId(), club);
            byCode.put(club.getInviteCode(), club);
        }

        @Override
        public void update(ReadingClub club) {
            byId.put(club.getId(), club);
            byCode.put(club.getInviteCode(), club);
        }

        @Override
        public List<ReadingClub> findAll() {
            return new ArrayList<>(byId.values());
        }

        @Override
        public boolean isMember(long clubId, long userId) {
            ReadingClub club = byId.get(clubId);
            return club != null && club.getMemberUserIds().contains(userId);
        }

        @Override
        public void addMember(long clubId, long userId) {
            ReadingClub club = byId.get(clubId);
            if (club == null) {
                return;
            }
            synchronized (club) {
                if (!club.getMemberUserIds().contains(userId)) {
                    club.getMemberUserIds().add(userId);
                }
            }
        }

        @Override
        public int countMembers(long clubId) {
            ReadingClub club = byId.get(clubId);
            return club == null ? 0 : club.getMemberUserIds().size();
        }

        @Override
        public int count() {
            return byId.size();
        }

        @Override
        public boolean tryAddMember(long clubId, long userId, int maxMembers) {
            ReadingClub club = byId.get(clubId);
            if (club == null) {
                return false;
            }
            synchronized (club) {
                if (club.getMemberUserIds().contains(userId)) {
                    return true;
                }
                if (club.getMemberUserIds().size() >= maxMembers) {
                    return false;
                }
                club.getMemberUserIds().add(userId);
                return true;
            }
        }
    }

    static final class InMemoryClubPostRepository implements ClubPostRepository {
        private final Map<Long, ClubPost> byId = new ConcurrentHashMap<>();
        private final Map<Long, List<ClubPost>> byClub = new ConcurrentHashMap<>();
        private final AtomicLong ids = new AtomicLong(1);

        @Override
        public void insert(ClubPost post) {
            if (post.getId() <= 0) {
                post.assignId(ids.incrementAndGet());
            } else {
                ids.accumulateAndGet(post.getId(), Math::max);
            }
            byId.put(post.getId(), post);
            byClub.computeIfAbsent(post.getClubId(), k -> new CopyOnWriteArrayList<>()).add(post);
        }

        @Override
        public Optional<ClubPost> findById(long postId) {
            return Optional.ofNullable(byId.get(postId));
        }

        @Override
        public List<ClubPost> listByClub(long clubId) {
            List<ClubPost> list = byClub.get(clubId);
            return list == null ? List.of() : new ArrayList<>(list);
        }

        @Override
        public void update(ClubPost post) {
            byId.put(post.getId(), post);
        }

        @Override
        public int count() {
            return byId.size();
        }
    }

    // ------------------------------------------------------------------ 统计 / 徽章 / 番茄钟

    static final class InMemoryDailyStatRepository implements DailyStatRepository {
        private final Map<String, DailyStat> byKey = new ConcurrentHashMap<>();

        @Override
        public Optional<DailyStat> find(long userId, LocalDate date) {
            return Optional.ofNullable(byKey.get(userId + ":" + date));
        }

        @Override
        public void save(DailyStat stat) {
            byKey.put(stat.getUserId() + ":" + stat.getDate(), stat);
        }

        @Override
        public List<DailyStat> listByUser(long userId) {
            return byKey.values().stream().filter(s -> s.getUserId() == userId).toList();
        }
    }

    static final class InMemoryBadgeRepository implements BadgeRepository {
        private final Map<Long, Map<String, Map<String, Object>>> byUser = new ConcurrentHashMap<>();

        @Override
        public List<Map<String, Object>> listByUser(long userId) {
            return new ArrayList<>(byUser.getOrDefault(userId, Map.of()).values());
        }

        @Override
        public boolean insertIfAbsent(long userId, String code, String name, String description, long unlockedAt) {
            Map<String, Object> badge = new LinkedHashMap<>();
            badge.put("badgeCode", code);
            badge.put("badgeName", name);
            badge.put("description", description == null ? "" : description);
            badge.put("unlockedAt", unlockedAt);
            return byUser.computeIfAbsent(userId, k -> new ConcurrentHashMap<>()).putIfAbsent(code, badge) == null;
        }
    }

    // ------------------------------------------------------------------ AI 会话 / 审计日志

    static final class InMemoryAiSessionRepository implements AiSessionRepository {
        private static final int MAX_SESSIONS = 5000;
        private final List<Map<String, Object>> sessions = Collections.synchronizedList(new ArrayList<>());

        @Override
        public void append(Map<String, Object> session) {
            synchronized (sessions) {
                sessions.add(session);
                if (sessions.size() > MAX_SESSIONS) {
                    sessions.subList(0, sessions.size() - MAX_SESSIONS).clear();
                }
            }
        }

        @Override
        public List<Map<String, Object>> listAll() {
            synchronized (sessions) {
                return new ArrayList<>(sessions);
            }
        }

        @Override
        public int count() {
            return sessions.size();
        }

        @Override
        public long totalTokens() {
            synchronized (sessions) {
                return sessions.stream().mapToLong(s -> num(s.get("promptTokens")) + num(s.get("completionTokens"))).sum();
            }
        }

        private long num(Object v) {
            return v instanceof Number n ? n.longValue() : 0L;
        }
    }

    static final class InMemoryAuditLogRepository implements AuditLogRepository {
        private final List<Map<String, Object>> logs = Collections.synchronizedList(new ArrayList<>());

        @Override
        public void append(Map<String, Object> log) {
            logs.add(log);
        }

        @Override
        public List<Map<String, Object>> listAll() {
            synchronized (logs) {
                return new ArrayList<>(logs);
            }
        }

        @Override
        public int count() {
            return logs.size();
        }
    }

    // ------------------------------------------------------------------ Redis 型：黑名单 / 登录失败 / 幂等 / 配额

    static final class InMemoryTokenBlacklist implements TokenBlacklist {
        private final Map<String, Long> expires = new ConcurrentHashMap<>();

        @Override
        public void revoke(String jti, long ttlMillis) {
            if (jti == null || jti.isBlank()) {
                return;
            }
            long now = System.currentTimeMillis();
            if (expires.size() > 1024) {
                expires.entrySet().removeIf(e -> e.getValue() < now);
            }
            expires.put(jti, now + Math.max(ttlMillis, 60_000L));
        }

        @Override
        public boolean isRevoked(String jti) {
            Long exp = expires.get(jti);
            if (exp == null) {
                return false;
            }
            if (exp < System.currentTimeMillis()) {
                expires.remove(jti);
                return false;
            }
            return true;
        }
    }

    static final class InMemoryLoginAttemptStore implements LoginAttemptStore {
        private static final long WINDOW_MS = 15L * 60 * 1000;

        private static final class Rec {
            int count;
            long lockUntil;
            long windowStart = System.currentTimeMillis();
        }

        private final Map<String, Rec> records = new ConcurrentHashMap<>();

        @Override
        public int incrementFailure(String emailLower) {
            if (records.size() > 10_000) {
                long now = System.currentTimeMillis();
                records.entrySet().removeIf(e -> e.getValue().lockUntil > 0 && e.getValue().lockUntil <= now);
            }
            Rec rec = records.computeIfAbsent(emailLower, k -> new Rec());
            synchronized (rec) {
                long now = System.currentTimeMillis();
                if (rec.lockUntil > 0 && rec.lockUntil <= now) {
                    rec.count = 0;
                    rec.lockUntil = 0;
                }
                if (now - rec.windowStart > WINDOW_MS) {
                    rec.count = 0;
                    rec.windowStart = now;
                }
                return ++rec.count;
            }
        }

        @Override
        public long lockedUntil(String emailLower) {
            Rec rec = records.get(emailLower);
            if (rec == null) {
                return 0L;
            }
            synchronized (rec) {
                return rec.lockUntil > System.currentTimeMillis() ? rec.lockUntil : 0L;
            }
        }

        @Override
        public void lock(String emailLower, long untilMillis) {
            Rec rec = records.computeIfAbsent(emailLower, k -> new Rec());
            synchronized (rec) {
                rec.lockUntil = untilMillis;
            }
        }

        @Override
        public void reset(String emailLower) {
            records.remove(emailLower);
        }
    }

    static final class InMemoryIdempotencyStore implements IdempotencyStore {
        private record Entry(Map<String, Object> body, long expiresAt) {}

        private final Map<String, Entry> cache = new ConcurrentHashMap<>();

        @Override
        public Optional<Map<String, Object>> find(long userId, String clientRequestId) {
            if (clientRequestId == null || clientRequestId.isBlank()) {
                return Optional.empty();
            }
            Entry e = cache.get(key(userId, clientRequestId));
            if (e == null) {
                return Optional.empty();
            }
            if (e.expiresAt() <= System.currentTimeMillis()) {
                cache.remove(key(userId, clientRequestId));
                return Optional.empty();
            }
            return Optional.of(e.body());
        }

        @Override
        public void put(long userId, String clientRequestId, Map<String, Object> body, long ttlMillis) {
            if (clientRequestId == null || clientRequestId.isBlank()) {
                return;
            }
            long now = System.currentTimeMillis();
            if (cache.size() > 1000) {
                cache.entrySet().removeIf(e -> e.getValue().expiresAt() <= now);
            }
            cache.put(key(userId, clientRequestId), new Entry(body, now + ttlMillis));
        }

        private String key(long userId, String reqId) {
            return userId + ":" + reqId;
        }
    }

    static final class InMemoryQuotaStore implements QuotaStore {
        private static final long WINDOW_MS = 60_000L;

        private final Map<String, Integer> dailyUsage = new ConcurrentHashMap<>();
        private final Map<Long, Deque<Long>> minuteWindows = new ConcurrentHashMap<>();

        @Override
        public synchronized QuotaLease tryAcquire(long userId, int dailyQuota, int maxPerMinute) {
            long now = System.currentTimeMillis();
            Deque<Long> q = minuteWindows.computeIfAbsent(userId, k -> new ArrayDeque<>());
            while (!q.isEmpty() && now - q.peekFirst() >= WINDOW_MS) {
                q.pollFirst();
            }
            if (q.size() >= maxPerMinute) {
                throw rateLimited();
            }
            String todaySuffix = ":" + LocalDate.now();
            if (dailyUsage.size() > 4096) {
                dailyUsage.keySet().removeIf(k -> !k.endsWith(todaySuffix));
            }
            String dayKey = userId + todaySuffix;
            int used = dailyUsage.getOrDefault(dayKey, 0);
            if (used >= dailyQuota) {
                throw quotaExhausted();
            }
            q.addLast(now);
            dailyUsage.put(dayKey, used + 1);
            return new QuotaLease(dailyQuota - (used + 1), dayKey, now, now + ":" + java.util.UUID.randomUUID());
        }

        @Override
        public synchronized void rollback(long userId, QuotaLease lease) {
            String key = (lease != null && lease.dayKey() != null) ? lease.dayKey() : userId + ":" + LocalDate.now();
            Integer used = dailyUsage.get(key);
            if (used != null && used > 0) {
                dailyUsage.put(key, used - 1);
            }
            Deque<Long> q = minuteWindows.get(userId);
            if (q != null && !q.isEmpty()) {
                if (lease != null && lease.member() != null) {
                    String[] parts = lease.member().split(":", 2);
                    if (parts.length == 2 && parts[0].matches("\\d+")) {
                        q.removeLastOccurrence(Long.parseLong(parts[0]));
                    } else {
                        q.pollLast();
                    }
                } else if (lease != null && lease.acquiredAt() > 0) {
                    q.removeLastOccurrence(lease.acquiredAt());
                } else {
                    q.pollLast();
                }
            }
        }

        @Override
        public int remaining(long userId, int dailyQuota) {
            int used = dailyUsage.getOrDefault(userId + ":" + LocalDate.now(), 0);
            return Math.max(0, dailyQuota - used);
        }
    }
}
