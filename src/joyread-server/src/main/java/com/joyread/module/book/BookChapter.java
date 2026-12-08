package com.joyread.module.book;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 书籍章节目录与检索切片实体（对应 book_chapter 表）
 */
public class BookChapter {
    private final long id;
    private final long bookId;
    private final int chapterIndex;
    private final String title;
    private final String startLocator;
    private final int wordCount;
    private final String plainTextExcerpt;
    private String summaryCache;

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
    }

    public long getId() { return id; }
    public long getBookId() { return bookId; }
    public int getChapterIndex() { return chapterIndex; }
    public String getTitle() { return title; }
    public String getStartLocator() { return startLocator; }
    public int getWordCount() { return wordCount; }
    public String getPlainTextExcerpt() { return plainTextExcerpt; }
    public String getSummaryCache() { return summaryCache; }
    public void setSummaryCache(String summaryCache) { this.summaryCache = summaryCache; }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("bookId", bookId);
        m.put("chapterIndex", chapterIndex);
        m.put("title", title);
        m.put("startLocator", startLocator);
        m.put("wordCount", wordCount);
        m.put("summaryCache", summaryCache);
        return m;
    }
}
