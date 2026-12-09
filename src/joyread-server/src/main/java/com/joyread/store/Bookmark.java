package com.joyread.store;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 跨端书签实体（对应 bookmark 表）。
 */
public final class Bookmark {
    private long id;
    private final long userId;
    private final long bookId;
    private final int chapterIndex;
    private final String locator;
    private String label;
    private final long createdAt;
    private long updatedAt;

    public Bookmark(long id, long userId, long bookId, int chapterIndex, String locator,
                    String label, long createdAt, long updatedAt) {
        this.id = id;
        this.userId = userId;
        this.bookId = bookId;
        this.chapterIndex = chapterIndex;
        this.locator = locator;
        this.label = label;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    /** 持久化层回填：插入后由数据库自增主键赋值（业务代码请勿调用）。 */
    public void assignId(long id) { this.id = id; }

    public long getId() { return id; }
    public long getUserId() { return userId; }
    public long getBookId() { return bookId; }
    public int getChapterIndex() { return chapterIndex; }
    public String getLocator() { return locator; }
    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }
    public long getCreatedAt() { return createdAt; }
    public long getUpdatedAt() { return updatedAt; }
    public void touch(long now) { this.updatedAt = now; }

    /** 对外 JSON 字段保持与历史契约一致（id/bookId/chapterIndex/locator/label/createdAt[/updatedAt]）。 */
    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("bookId", bookId);
        m.put("chapterIndex", chapterIndex);
        m.put("locator", locator);
        m.put("label", label);
        m.put("createdAt", createdAt);
        m.put("updatedAt", updatedAt);
        return m;
    }
}
