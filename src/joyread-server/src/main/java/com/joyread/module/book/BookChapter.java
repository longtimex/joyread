package com.joyread.module.book;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 书籍章节目录与检索切片实体（对应 book_chapter 表）
 */
public class BookChapter {
    private static final long SUMMARY_CACHE_TTL_MS = 7L * 24 * 3600 * 1000;

    private long id;
    private final long bookId;
    private final int chapterIndex;
    private final String title;
    private final String startLocator;
    private final int wordCount;
    private final String plainTextExcerpt;
    private volatile String summaryCache;
    private volatile long summaryCachedAt;

    public BookChapter(long id, long bookId, int chapterIndex, String title,
                       String startLocator, String plainTextExcerpt, String summaryCache) {
        this.id = id;
        this.bookId = bookId;
        this.chapterIndex = chapterIndex;
        this.title = title;
        this.startLocator = startLocator;
        this.plainTextExcerpt = plainTextExcerpt == null ? "" : plainTextExcerpt;
        this.wordCount = this.plainTextExcerpt.length();
        this.summaryCache = summaryCache;
        this.summaryCachedAt = (summaryCache != null && !summaryCache.isBlank()) ? System.currentTimeMillis() : 0L;
    }

    /** 持久化层回填：插入后由数据库自增主键赋值（业务代码请勿调用）。 */
    public void assignId(long id) { this.id = id; }

    public long getId() { return id; }
    public long getBookId() { return bookId; }
    public int getChapterIndex() { return chapterIndex; }
    public String getTitle() { return title; }
    public String getStartLocator() { return startLocator; }
    public int getWordCount() { return wordCount; }
    public String getPlainTextExcerpt() { return plainTextExcerpt; }
    public String getSummaryCache() { return summaryCache; }

    public boolean hasFreshSummaryCache() {
        String cached = this.summaryCache;
        if (cached == null || cached.isBlank()) return false;
        long ts = this.summaryCachedAt;
        return ts == 0L || (System.currentTimeMillis() - ts) <= SUMMARY_CACHE_TTL_MS;
    }

    public void setSummaryCache(String summaryCache) {
        this.summaryCache = summaryCache;
        this.summaryCachedAt = (summaryCache != null && !summaryCache.isBlank()) ? System.currentTimeMillis() : 0L;
    }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("bookId", bookId);
        m.put("chapterIndex", chapterIndex);
        m.put("title", title);
        m.put("startLocator", startLocator);
        m.put("wordCount", wordCount);
        m.put("plainTextExcerpt", plainTextExcerpt);
        m.put("summaryCache", summaryCache);
        return m;
    }
}
