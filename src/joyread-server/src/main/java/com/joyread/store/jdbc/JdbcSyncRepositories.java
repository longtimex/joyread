package com.joyread.store.jdbc;

import com.joyread.common.JsonUtil;
import com.joyread.module.reader.Annotation;
import com.joyread.module.reader.ReadingProgress;
import com.joyread.store.AnnotationRepository;
import com.joyread.store.Bookmark;
import com.joyread.store.BookmarkRepository;
import com.joyread.store.ProgressRepository;
import com.joyread.store.SyncCursorRepository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 同步引擎三张表 + 用户同步游标的 MySQL 实现
 * （reading_progress / annotation / bookmark / sys_user.sync_seq）。
 */
public final class JdbcSyncRepositories {

    private JdbcSyncRepositories() {
    }

    // ------------------------------------------------------------------ 阅读进度

    private static final String PROGRESS_COLUMNS =
            "user_id, book_id, locator, progress_percent, current_chapter_index, device_platform, sync_version, client_updated_at";

    private static ReadingProgress mapProgress(ResultSet rs) throws SQLException {
        return new ReadingProgress(rs.getLong("user_id"), rs.getLong("book_id"), rs.getString("locator"),
                rs.getDouble("progress_percent"), rs.getInt("current_chapter_index"),
                rs.getString("device_platform"), rs.getLong("sync_version"), rs.getLong("client_updated_at"));
    }

    public static ProgressRepository progress(Db db) {
        return new ProgressRepository() {
            @Override
            public Optional<ReadingProgress> find(long userId, long bookId) {
                return db.queryOne("SELECT " + PROGRESS_COLUMNS + " FROM reading_progress WHERE user_id = ? AND book_id = ?",
                        JdbcSyncRepositories::mapProgress, userId, bookId);
            }

            @Override
            public void upsert(ReadingProgress p) {
                int rows = db.update("UPDATE reading_progress SET locator = ?, progress_percent = ?, "
                                + "current_chapter_index = ?, device_platform = ?, sync_version = ?, client_updated_at = ? "
                                + "WHERE user_id = ? AND book_id = ?",
                        p.getLocator(), p.getProgressPercent(), p.getCurrentChapterIndex(), p.getDevicePlatform(),
                        p.getSyncVersion(), p.getClientUpdatedAt(), p.getUserId(), p.getBookId());
                if (rows == 0) {
                    db.update("INSERT INTO reading_progress (" + PROGRESS_COLUMNS + ") VALUES (?,?,?,?,?,?,?,?)",
                            p.getUserId(), p.getBookId(), p.getLocator(), p.getProgressPercent(),
                            p.getCurrentChapterIndex(), p.getDevicePlatform(), p.getSyncVersion(), p.getClientUpdatedAt());
                }
            }

            @Override
            public List<ReadingProgress> listByUser(long userId) {
                return db.query("SELECT " + PROGRESS_COLUMNS + " FROM reading_progress WHERE user_id = ?",
                        JdbcSyncRepositories::mapProgress, userId);
            }

            @Override
            public List<ReadingProgress> listByUserSince(long userId, long cursor) {
                return db.query("SELECT " + PROGRESS_COLUMNS + " FROM reading_progress "
                        + "WHERE user_id = ? AND sync_version > ? ORDER BY sync_version",
                        JdbcSyncRepositories::mapProgress, userId, cursor);
            }
        };
    }

    // ------------------------------------------------------------------ 批注

    private static final String ANNOTATION_COLUMNS =
            "uuid, user_id, book_id, type, chapter_index, locator_range, quote_text, note_content, color, "
                    + "tags_json, conflict_backup_json, is_deleted, sync_version, client_updated_at";

    @SuppressWarnings("unchecked")
    private static Annotation mapAnnotation(ResultSet rs) throws SQLException {
        Annotation a = new Annotation(rs.getString("uuid"), rs.getLong("user_id"), rs.getLong("book_id"),
                rs.getString("type"), rs.getInt("chapter_index"), rs.getString("locator_range"),
                rs.getString("quote_text"), rs.getString("note_content"), rs.getString("color"),
                rs.getLong("sync_version"), rs.getLong("client_updated_at"));
        String tagsJson = rs.getString("tags_json");
        if (tagsJson != null && !tagsJson.isBlank()) {
            List<String> tags = new ArrayList<>();
            for (Object t : JsonUtil.parseArray(tagsJson)) {
                tags.add(String.valueOf(t));
            }
            a.setTags(tags);
        }
        String backupsJson = rs.getString("conflict_backup_json");
        if (backupsJson != null && !backupsJson.isBlank()) {
            List<Map<String, Object>> backups = new ArrayList<>();
            for (Object item : JsonUtil.parseArray(backupsJson)) {
                if (item instanceof Map<?, ?> m) {
                    backups.add((Map<String, Object>) m);
                }
            }
            a.setConflictBackups(backups);
        }
        a.setDeleted(rs.getInt("is_deleted") == 1);
        return a;
    }

    public static AnnotationRepository annotations(Db db) {
        return new AnnotationRepository() {
            @Override
            public Optional<Annotation> findByUuid(String uuid) {
                return db.queryOne("SELECT " + ANNOTATION_COLUMNS + " FROM annotation WHERE uuid = ?",
                        JdbcSyncRepositories::mapAnnotation, uuid);
            }

            @Override
            public void upsert(Annotation a) {
                int rows = db.update("UPDATE annotation SET type = ?, chapter_index = ?, locator_range = ?, "
                                + "quote_text = ?, note_content = ?, color = ?, tags_json = ?, conflict_backup_json = ?, "
                                + "is_deleted = ?, sync_version = ?, client_updated_at = ? WHERE uuid = ?",
                        a.getType(), a.getChapterIndex(), a.getLocatorRange(), a.getQuoteText(), a.getNoteContent(),
                        a.getColor(), JsonUtil.stringify(a.getTags()), JsonUtil.stringify(a.getConflictBackups()),
                        a.isDeleted() ? 1 : 0, a.getSyncVersion(), a.getClientUpdatedAt(), a.getUuid());
                if (rows == 0) {
                    db.update("INSERT INTO annotation (" + ANNOTATION_COLUMNS + ") VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                            a.getUuid(), a.getUserId(), a.getBookId(), a.getType(), a.getChapterIndex(),
                            a.getLocatorRange(), a.getQuoteText(), a.getNoteContent(), a.getColor(),
                            JsonUtil.stringify(a.getTags()), JsonUtil.stringify(a.getConflictBackups()),
                            a.isDeleted() ? 1 : 0, a.getSyncVersion(), a.getClientUpdatedAt());
                }
            }

            @Override
            public List<Annotation> listByUser(long userId, Long bookIdFilter, boolean includeDeleted) {
                StringBuilder sql = new StringBuilder("SELECT ").append(ANNOTATION_COLUMNS)
                        .append(" FROM annotation WHERE user_id = ?");
                List<Object> args = new ArrayList<>();
                args.add(userId);
                if (!includeDeleted) {
                    sql.append(" AND is_deleted = 0");
                }
                if (bookIdFilter != null) {
                    sql.append(" AND book_id = ?");
                    args.add(bookIdFilter);
                }
                sql.append(" ORDER BY chapter_index, uuid");
                return db.query(sql.toString(), JdbcSyncRepositories::mapAnnotation, args.toArray());
            }

            @Override
            public List<Annotation> listByUserSince(long userId, long cursor) {
                return db.query("SELECT " + ANNOTATION_COLUMNS + " FROM annotation "
                                + "WHERE user_id = ? AND sync_version > ? ORDER BY sync_version",
                        JdbcSyncRepositories::mapAnnotation, userId, cursor);
            }
        };
    }

    // ------------------------------------------------------------------ 书签

    private static final String BOOKMARK_COLUMNS =
            "id, user_id, book_id, chapter_index, locator, label, created_at, updated_at";

    private static Bookmark mapBookmark(ResultSet rs) throws SQLException {
        return new Bookmark(rs.getLong("id"), rs.getLong("user_id"), rs.getLong("book_id"),
                rs.getInt("chapter_index"), rs.getString("locator"), rs.getString("label"),
                Db.millis(rs.getTimestamp("created_at")), Db.millis(rs.getTimestamp("updated_at")));
    }

    public static BookmarkRepository bookmarks(Db db) {
        return new BookmarkRepository() {
            @Override
            public List<Bookmark> listByUserAndBook(long userId, long bookId) {
                return db.query("SELECT " + BOOKMARK_COLUMNS + " FROM bookmark WHERE user_id = ? AND book_id = ? "
                        + "ORDER BY created_at, id", JdbcSyncRepositories::mapBookmark, userId, bookId);
            }

            @Override
            public Optional<Bookmark> findByLocator(long userId, long bookId, String locator) {
                return db.queryOne("SELECT " + BOOKMARK_COLUMNS + " FROM bookmark "
                                + "WHERE user_id = ? AND book_id = ? AND locator = ?",
                        JdbcSyncRepositories::mapBookmark, userId, bookId, locator);
            }

            @Override
            public void insert(Bookmark bm) {
                if (bm.getId() <= 0) {
                    long id = db.insert("INSERT INTO bookmark (user_id, book_id, chapter_index, locator, label, "
                                    + "created_at, updated_at) VALUES (?,?,?,?,?,?,?)",
                            bm.getUserId(), bm.getBookId(), bm.getChapterIndex(), bm.getLocator(),
                            bm.getLabel(), Db.ts(bm.getCreatedAt()), Db.ts(bm.getUpdatedAt()));
                    bm.assignId(id);
                } else {
                    db.update("INSERT INTO bookmark (" + BOOKMARK_COLUMNS + ") VALUES (?,?,?,?,?,?,?,?)",
                            bm.getId(), bm.getUserId(), bm.getBookId(), bm.getChapterIndex(), bm.getLocator(),
                            bm.getLabel(), Db.ts(bm.getCreatedAt()), Db.ts(bm.getUpdatedAt()));
                }
            }

            @Override
            public void update(Bookmark bm) {
                db.update("UPDATE bookmark SET label = ?, updated_at = ? WHERE id = ?",
                        bm.getLabel(), Db.ts(bm.getUpdatedAt()), bm.getId());
            }

            @Override
            public boolean deleteById(long userId, long bookId, long bookmarkId) {
                return db.update("DELETE FROM bookmark WHERE id = ? AND user_id = ? AND book_id = ?",
                        bookmarkId, userId, bookId) > 0;
            }
        };
    }

    // ------------------------------------------------------------------ 用户同步游标

    public static SyncCursorRepository syncCursor(Db db) {
        return new SyncCursorRepository() {
            @Override
            public long lockAndRead(long userId) {
                // 必须在事务内调用，否则行锁立即释放；为 0 表示用户游标行缺失
                return db.queryLong("SELECT sync_seq FROM sys_user WHERE id = ? FOR UPDATE", userId);
            }

            @Override
            public void update(long userId, long seq) {
                db.update("UPDATE sys_user SET sync_seq = ? WHERE id = ?", seq, userId);
            }

            @Override
            public void recordChange(long userId, long syncVersion, String entityType, String entityKey) {
                db.update("INSERT INTO sync_change_log (user_id, sync_version, entity_type, entity_key) "
                        + "VALUES (?,?,?,?)", userId, syncVersion, entityType, entityKey);
            }

            @Override
            public List<Map<String, Object>> listChanges(long userId) {
                return db.query("SELECT sync_version, entity_type, entity_key FROM sync_change_log "
                                + "WHERE user_id = ? ORDER BY sync_version",
                        rs -> {
                            Map<String, Object> m = new LinkedHashMap<>();
                            m.put("syncVersion", rs.getLong("sync_version"));
                            m.put("entityType", rs.getString("entity_type"));
                            m.put("entityKey", rs.getString("entity_key"));
                            return m;
                        },
                        userId);
            }

            @Override
            public int countChanges(long userId) {
                return (int) db.queryLong("SELECT COUNT(*) FROM sync_change_log WHERE user_id = ?", userId);
            }

            @Override
            public long next(long userId) {
                return db.inTx(() -> {
                    long nextSeq = lockAndRead(userId) + 1;
                    update(userId, nextSeq);
                    return nextSeq;
                });
            }

            @Override
            public long current(long userId) {
                return db.queryLong("SELECT sync_seq FROM sys_user WHERE id = ?", userId);
            }
        };
    }

    /** 供扩展：把批注冲突副本列表写成可读 JSON（保留在仓储层以便复用）。 */
    static String backupsJson(List<Map<String, Object>> backups) {
        List<Map<String, Object>> normalized = new ArrayList<>();
        for (Map<String, Object> b : backups) {
            normalized.add(new LinkedHashMap<>(b));
        }
        return JsonUtil.stringify(normalized);
    }
}
