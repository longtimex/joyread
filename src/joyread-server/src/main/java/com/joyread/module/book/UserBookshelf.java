package com.joyread.module.book;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 用户个人书架关联实体（对应 user_bookshelf 表，含阅读状态流转、评星短评与 30 天回收站）
 */
public class UserBookshelf {
    public enum ReadStatus { WANT, READING, FINISHED, ARCHIVED }

    private long id;
    private final long userId;
    private final long bookId;
    private String categoryName = "默认书架";
    private List<String> tags = new ArrayList<>();
    private ReadStatus readStatus = ReadStatus.WANT;
    private Integer rating;
    private String shortReview;
    private boolean pinned;
    private boolean deleted;
    private Long deletedAt;
    private Long lastReadAt;

    public UserBookshelf(long id, long userId, long bookId, String categoryName) {
        this.id = id;
        this.userId = userId;
        this.bookId = bookId;
        if (categoryName != null && !categoryName.isBlank()) {
            this.categoryName = categoryName;
        }
    }

    /** 持久化层回填：插入后由数据库自增主键赋值（业务代码请勿调用）。 */
    public void assignId(long id) { this.id = id; }

    public long getId() { return id; }
    public long getUserId() { return userId; }
    public long getBookId() { return bookId; }
    public String getCategoryName() { return categoryName; }
    public void setCategoryName(String categoryName) { this.categoryName = categoryName; }
    public List<String> getTags() { return tags; }
    public void setTags(List<String> tags) { this.tags = tags; }
    public ReadStatus getReadStatus() { return readStatus; }
    public void setReadStatus(ReadStatus readStatus) { this.readStatus = readStatus; }
    public Integer getRating() { return rating; }
    public void setRating(Integer rating) { this.rating = rating; }
    public String getShortReview() { return shortReview; }
    public void setShortReview(String shortReview) { this.shortReview = shortReview; }
    public boolean isPinned() { return pinned; }
    public void setPinned(boolean pinned) { this.pinned = pinned; }
    public boolean isDeleted() { return deleted; }
    public void setDeleted(boolean deleted) {
        this.deleted = deleted;
        this.deletedAt = deleted ? System.currentTimeMillis() : null;
    }
    public Long getDeletedAt() { return deletedAt; }
    public Long getLastReadAt() { return lastReadAt; }
    public void setLastReadAt(Long lastReadAt) { this.lastReadAt = lastReadAt; }

    public Map<String, Object> toMap(Book book) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("shelfId", id);
        m.put("bookId", bookId);
        m.put("categoryName", categoryName);
        m.put("tags", tags);
        m.put("readStatus", readStatus.name());
        m.put("rating", rating);
        m.put("shortReview", shortReview);
        m.put("pinned", pinned);
        m.put("deleted", deleted);
        m.put("lastReadAt", lastReadAt);
        if (book != null) {
            m.put("book", book.toMap());
        }
        return m;
    }
}
