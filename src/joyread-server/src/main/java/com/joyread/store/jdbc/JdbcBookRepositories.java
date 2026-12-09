package com.joyread.store.jdbc;

import com.joyread.common.JsonUtil;
import com.joyread.module.book.Book;
import com.joyread.module.book.BookChapter;
import com.joyread.module.book.UserBookshelf;
import com.joyread.store.BookRepository;
import com.joyread.store.ChapterRepository;
import com.joyread.store.ShelfRepository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 书籍 / 章节 / 书架仓储的 MySQL 实现（对应 book / book_chapter / user_bookshelf 表）。
 */
public final class JdbcBookRepositories {

    private JdbcBookRepositories() {
    }

    private static final String BOOK_COLUMNS =
            "id, title, author, format, file_hash, file_size, object_key, cover_url, total_words, total_chapters, "
                    + "is_public_sample, parse_status, parse_error, uploader_id";

    private static Book mapBook(ResultSet rs) throws SQLException {
        Book b = new Book(rs.getLong("id"), rs.getString("title"), rs.getString("author"),
                Book.BookFormat.valueOf(rs.getString("format")), rs.getString("file_hash"),
                rs.getLong("file_size"), rs.getString("object_key"), rs.getLong("uploader_id"));
        b.setCoverUrl(rs.getString("cover_url"));
        b.setTotalWords(rs.getInt("total_words"));
        b.setTotalChapters(rs.getInt("total_chapters"));
        b.setPublicSample(rs.getInt("is_public_sample") == 1);
        b.setParseStatus(Book.ParseStatus.valueOf(rs.getString("parse_status")));
        b.setParseError(rs.getString("parse_error"));
        return b;
    }

    public static BookRepository books(Db db) {
        return new BookRepository() {
            @Override
            public Optional<Book> findById(long id) {
                return db.queryOne("SELECT " + BOOK_COLUMNS + " FROM book WHERE id = ?", JdbcBookRepositories::mapBook, id);
            }

            @Override
            public Optional<Book> findByFileHash(String fileHash) {
                return db.queryOne("SELECT " + BOOK_COLUMNS + " FROM book WHERE file_hash = ?",
                        JdbcBookRepositories::mapBook, fileHash);
            }

            @Override
            public void insert(Book book) {
                if (book.getId() <= 0) {
                    long id = db.insert("INSERT INTO book (title, author, format, file_hash, file_size, object_key, "
                                    + "cover_url, total_words, total_chapters, is_public_sample, parse_status, parse_error, "
                                    + "uploader_id) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)",
                            book.getTitle(), book.getAuthor(), book.getFormat().name(), book.getFileHash(),
                            book.getFileSize(), book.getObjectKey(), book.getCoverUrl(), book.getTotalWords(),
                            book.getTotalChapters(), book.isPublicSample() ? 1 : 0,
                            book.getParseStatus().name(), book.getParseError(), book.getUploaderId());
                    book.assignId(id);
                } else {
                    try {
                        db.update("INSERT INTO book (" + BOOK_COLUMNS + ") VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                                book.getId(), book.getTitle(), book.getAuthor(), book.getFormat().name(),
                                book.getFileHash(), book.getFileSize(), book.getObjectKey(), book.getCoverUrl(),
                                book.getTotalWords(), book.getTotalChapters(), book.isPublicSample() ? 1 : 0,
                                book.getParseStatus().name(), book.getParseError(), book.getUploaderId());
                    } catch (DuplicateKeyException e) {
                        // 重启后重复预置公版书：按主键幂等覆盖，不中断启动
                        db.update("UPDATE book SET title = ?, author = ?, cover_url = ?, total_words = ?, "
                                        + "total_chapters = ?, is_public_sample = ?, parse_status = ?, parse_error = ? "
                                        + "WHERE id = ?",
                                book.getTitle(), book.getAuthor(), book.getCoverUrl(), book.getTotalWords(),
                                book.getTotalChapters(), book.isPublicSample() ? 1 : 0,
                                book.getParseStatus().name(), book.getParseError(), book.getId());
                    }
                }
            }

            @Override
            public void update(Book book) {
                int rows = db.update("UPDATE book SET title = ?, author = ?, cover_url = ?, total_words = ?, "
                                + "total_chapters = ?, is_public_sample = ?, parse_status = ?, parse_error = ? WHERE id = ?",
                        book.getTitle(), book.getAuthor(), book.getCoverUrl(), book.getTotalWords(),
                        book.getTotalChapters(), book.isPublicSample() ? 1 : 0, book.getParseStatus().name(),
                        book.getParseError(), book.getId());
                if (rows == 0) {
                    insert(book);
                }
            }

            @Override
            public List<Book> findAll() {
                return db.query("SELECT " + BOOK_COLUMNS + " FROM book ORDER BY id", JdbcBookRepositories::mapBook);
            }

            @Override
            public List<Book> findReadyPublicSamples() {
                return db.query("SELECT " + BOOK_COLUMNS + " FROM book WHERE is_public_sample = 1 AND parse_status = 'READY' ORDER BY id",
                        JdbcBookRepositories::mapBook);
            }

            @Override
            public boolean markParsingIfUploading(long bookId) {
                return db.update("UPDATE book SET parse_status = 'PARSING' WHERE id = ? AND parse_status = 'UPLOADING'",
                        bookId) > 0;
            }
        };
    }

    private static final String CHAPTER_COLUMNS =
            "id, book_id, chapter_index, title, start_locator, word_count, plain_text_excerpt, summary_cache";

    private static BookChapter mapChapter(ResultSet rs) throws SQLException {
        return new BookChapter(rs.getLong("id"), rs.getLong("book_id"), rs.getInt("chapter_index"),
                rs.getString("title"), rs.getString("start_locator"),
                rs.getString("plain_text_excerpt"), rs.getString("summary_cache"));
    }

    public static ChapterRepository chapters(Db db) {
        return new ChapterRepository() {
            @Override
            public List<BookChapter> listByBook(long bookId) {
                return db.query("SELECT " + CHAPTER_COLUMNS + " FROM book_chapter WHERE book_id = ? ORDER BY chapter_index",
                        JdbcBookRepositories::mapChapter, bookId);
            }

            @Override
            public void replaceBookChapters(long bookId, List<BookChapter> chapters) {
                db.inTx(() -> {
                    db.update("DELETE FROM book_chapter WHERE book_id = ?", bookId);
                    for (BookChapter ch : chapters) {
                        if (ch.getId() <= 0) {
                            long id = db.insert("INSERT INTO book_chapter (book_id, chapter_index, title, start_locator, "
                                            + "word_count, plain_text_excerpt, summary_cache) VALUES (?,?,?,?,?,?,?)",
                                    bookId, ch.getChapterIndex(), ch.getTitle(), ch.getStartLocator(),
                                    ch.getWordCount(), ch.getPlainTextExcerpt(), ch.getSummaryCache());
                            ch.assignId(id);
                        } else {
                            db.update("INSERT INTO book_chapter (" + CHAPTER_COLUMNS + ") VALUES (?,?,?,?,?,?,?,?)",
                                    ch.getId(), bookId, ch.getChapterIndex(), ch.getTitle(), ch.getStartLocator(),
                                    ch.getWordCount(), ch.getPlainTextExcerpt(), ch.getSummaryCache());
                        }
                    }
                    return null;
                });
            }

            @Override
            public void updateSummaryCache(BookChapter chapter) {
                int rows = db.update("UPDATE book_chapter SET summary_cache = ? WHERE id = ?",
                        chapter.getSummaryCache(), chapter.getId());
                if (rows == 0) {
                    db.update("UPDATE book_chapter SET summary_cache = ? WHERE book_id = ? AND chapter_index = ?",
                            chapter.getSummaryCache(), chapter.getBookId(), chapter.getChapterIndex());
                }
            }
        };
    }

    private static final String SHELF_COLUMNS =
            "id, user_id, book_id, category_name, tags_json, read_status, rating, short_review, is_pinned, "
                    + "is_deleted, deleted_at, last_read_at";

    private static UserBookshelf mapShelf(ResultSet rs) throws SQLException {
        UserBookshelf s = new UserBookshelf(rs.getLong("id"), rs.getLong("user_id"),
                rs.getLong("book_id"), rs.getString("category_name"));
        String tagsJson = rs.getString("tags_json");
        if (tagsJson != null && !tagsJson.isBlank()) {
            List<String> tags = new ArrayList<>();
            for (Object t : JsonUtil.parseArray(tagsJson)) {
                tags.add(String.valueOf(t));
            }
            s.setTags(tags);
        }
        s.setReadStatus(UserBookshelf.ReadStatus.valueOf(rs.getString("read_status")));
        Object rating = rs.getObject("rating");
        s.setRating(rating == null ? null : ((Number) rating).intValue());
        s.setShortReview(rs.getString("short_review"));
        s.setPinned(rs.getInt("is_pinned") == 1);
        s.setDeleted(rs.getInt("is_deleted") == 1);
        java.sql.Timestamp lastRead = rs.getTimestamp("last_read_at");
        s.setLastReadAt(lastRead == null ? null : lastRead.getTime());
        return s;
    }

    public static ShelfRepository shelves(Db db) {
        return new ShelfRepository() {
            @Override
            public List<UserBookshelf> listByUser(long userId, boolean includeDeleted) {
                return db.query("SELECT " + SHELF_COLUMNS + " FROM user_bookshelf WHERE user_id = ? AND is_deleted = ? "
                                + "ORDER BY is_pinned DESC, last_read_at DESC",
                        JdbcBookRepositories::mapShelf, userId, includeDeleted ? 1 : 0);
            }

            @Override
            public Optional<UserBookshelf> findByUserAndBook(long userId, long bookId) {
                return db.queryOne("SELECT " + SHELF_COLUMNS + " FROM user_bookshelf WHERE user_id = ? AND book_id = ?",
                        JdbcBookRepositories::mapShelf, userId, bookId);
            }

            @Override
            public void insert(UserBookshelf shelf) {
                if (shelf.getId() <= 0) {
                    long id = db.insert("INSERT INTO user_bookshelf (user_id, book_id, category_name, tags_json, "
                                    + "read_status, rating, short_review, is_pinned, is_deleted, deleted_at, last_read_at) "
                                    + "VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                            shelf.getUserId(), shelf.getBookId(), shelf.getCategoryName(),
                            JsonUtil.stringify(shelf.getTags()), shelf.getReadStatus().name(), shelf.getRating(),
                            shelf.getShortReview(), shelf.isPinned() ? 1 : 0, shelf.isDeleted() ? 1 : 0,
                            Db.ts(shelf.getDeletedAt()), Db.ts(shelf.getLastReadAt()));
                    shelf.assignId(id);
                } else {
                    db.update("INSERT INTO user_bookshelf (" + SHELF_COLUMNS + ") VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                            shelf.getId(), shelf.getUserId(), shelf.getBookId(), shelf.getCategoryName(),
                            JsonUtil.stringify(shelf.getTags()), shelf.getReadStatus().name(), shelf.getRating(),
                            shelf.getShortReview(), shelf.isPinned() ? 1 : 0, shelf.isDeleted() ? 1 : 0,
                            Db.ts(shelf.getDeletedAt()), Db.ts(shelf.getLastReadAt()));
                }
            }

            @Override
            public void update(UserBookshelf shelf) {
                int rows = db.update("UPDATE user_bookshelf SET category_name = ?, tags_json = ?, read_status = ?, "
                                + "rating = ?, short_review = ?, is_pinned = ?, is_deleted = ?, deleted_at = ?, "
                                + "last_read_at = ? WHERE user_id = ? AND book_id = ?",
                        shelf.getCategoryName(), JsonUtil.stringify(shelf.getTags()), shelf.getReadStatus().name(),
                        shelf.getRating(), shelf.getShortReview(), shelf.isPinned() ? 1 : 0,
                        shelf.isDeleted() ? 1 : 0, Db.ts(shelf.getDeletedAt()), Db.ts(shelf.getLastReadAt()),
                        shelf.getUserId(), shelf.getBookId());
                if (rows == 0) {
                    insert(shelf);
                }
            }
        };
    }
}
