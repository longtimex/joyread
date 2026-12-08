package com.joyread.module.reader;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 跨端阅读进度实体（对应 reading_progress 表，支持统一 Locator 锚点）
 */
public class ReadingProgress {
    private final long userId;
    private final long bookId;
    private String locator;
    private double progressPercent;
    private int currentChapterIndex;
    private String devicePlatform;
    private long syncVersion;
    private long clientUpdatedAt;
    private long updatedAt;

    public ReadingProgress(long userId, long bookId, String locator, double progressPercent,
                           int currentChapterIndex, String devicePlatform, long syncVersion, long clientUpdatedAt) {
        this.userId = userId;
        this.bookId = bookId;
        this.locator = locator;
        this.progressPercent = Math.max(0.0, Math.min(100.0, progressPercent));
        this.currentChapterIndex = Math.max(1, currentChapterIndex);
        this.devicePlatform = devicePlatform;
        this.syncVersion = syncVersion;
        this.clientUpdatedAt = clientUpdatedAt;
        this.updatedAt = System.currentTimeMillis();
    }

    public long getUserId() { return userId; }
    public long getBookId() { return bookId; }
    public String getLocator() { return locator; }
    public void setLocator(String locator) { this.locator = locator; }
    public double getProgressPercent() { return progressPercent; }
    public void setProgressPercent(double progressPercent) { this.progressPercent = Math.max(0.0, Math.min(100.0, progressPercent)); }
    public int getCurrentChapterIndex() { return currentChapterIndex; }
    public void setCurrentChapterIndex(int currentChapterIndex) { this.currentChapterIndex = Math.max(1, currentChapterIndex); }
    public String getDevicePlatform() { return devicePlatform; }
    public void setDevicePlatform(String devicePlatform) { this.devicePlatform = devicePlatform; }
    public long getSyncVersion() { return syncVersion; }
    public void setSyncVersion(long syncVersion) { this.syncVersion = syncVersion; }
    public long getClientUpdatedAt() { return clientUpdatedAt; }
    public void setClientUpdatedAt(long clientUpdatedAt) { this.clientUpdatedAt = clientUpdatedAt; }
    public long getUpdatedAt() { return updatedAt; }
    public void touch() { this.updatedAt = System.currentTimeMillis(); }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("userId", userId);
        m.put("bookId", bookId);
        m.put("locator", locator);
        m.put("progressPercent", Math.round(progressPercent * 100.0) / 100.0);
        m.put("currentChapterIndex", currentChapterIndex);
        m.put("devicePlatform", devicePlatform);
        m.put("syncVersion", syncVersion);
        m.put("clientUpdatedAt", clientUpdatedAt);
        return m;
    }
}
