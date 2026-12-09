package com.joyread.store;

import java.util.List;
import java.util.Optional;

/**
 * 跨端书签仓储（对应 bookmark 表，按 (user_id, book_id, locator) 去重）。
 */
public interface BookmarkRepository {
    List<Bookmark> listByUserAndBook(long userId, long bookId);

    Optional<Bookmark> findByLocator(long userId, long bookId, String locator);

    void insert(Bookmark bookmark);

    void update(Bookmark bookmark);

    boolean deleteById(long userId, long bookId, long bookmarkId);
}
