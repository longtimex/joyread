package com.joyread.store;

import com.joyread.module.reader.ReadingProgress;

import java.util.List;
import java.util.Optional;

/**
 * 跨端阅读进度仓储（对应 reading_progress 表，(user_id, book_id) 唯一）。
 */
public interface ProgressRepository {
    Optional<ReadingProgress> find(long userId, long bookId);

    void upsert(ReadingProgress progress);

    List<ReadingProgress> listByUser(long userId);

    /** Pull 增量：sync_version > cursor。 */
    List<ReadingProgress> listByUserSince(long userId, long cursor);
}
