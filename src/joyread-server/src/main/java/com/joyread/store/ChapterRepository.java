package com.joyread.store;

import com.joyread.module.book.BookChapter;

import java.util.List;

/**
 * 书籍章节仓储（对应 book_chapter 表）。
 */
public interface ChapterRepository {
    List<BookChapter> listByBook(long bookId);

    /** 解析完成后覆盖整本书的章节集合（事务内先删后插）。 */
    void replaceBookChapters(long bookId, List<BookChapter> chapters);

    /** 只回写 AI 章节摘要缓存，避免整章大字段重写。 */
    void updateSummaryCache(BookChapter chapter);
}
