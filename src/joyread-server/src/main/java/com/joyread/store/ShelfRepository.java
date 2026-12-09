package com.joyread.store;

import com.joyread.module.book.UserBookshelf;

import java.util.List;
import java.util.Optional;

/**
 * 用户个人书架仓储（对应 user_bookshelf 表）。
 */
public interface ShelfRepository {
    List<UserBookshelf> listByUser(long userId, boolean includeDeleted);

    Optional<UserBookshelf> findByUserAndBook(long userId, long bookId);

    void insert(UserBookshelf shelf);

    void update(UserBookshelf shelf);
}
