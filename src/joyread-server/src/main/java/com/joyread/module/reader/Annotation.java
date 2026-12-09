package com.joyread.module.reader;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 划线、书签与批注实体（对应 annotation 表，内置 conflictBackupHistory 实现 LWW 冲突零丢失）
 */
public class Annotation {
    private final String uuid;
    private final long userId;
    private final long bookId;
    private String type; // HIGHLIGHT / BOOKMARK / NOTE
    private int chapterIndex;
    private String locatorRange;
    private String quoteText;
    private String noteContent;
    private String color;
    private List<String> tags = new ArrayList<>();
    private final List<Map<String, Object>> conflictBackups = new ArrayList<>();
    private boolean deleted;
    private long syncVersion;
    private long clientUpdatedAt;

    public Annotation(String uuid, long userId, long bookId, String type, int chapterIndex,
                      String locatorRange, String quoteText, String noteContent, String color,
                      long syncVersion, long clientUpdatedAt) {
        this.uuid = uuid;
        this.userId = userId;
        this.bookId = bookId;
        this.type = type == null ? "HIGHLIGHT" : type;
        this.chapterIndex = Math.max(1, chapterIndex);
        this.locatorRange = locatorRange;
        this.quoteText = quoteText == null ? "" : quoteText;
        this.noteContent = noteContent == null ? "" : noteContent;
        this.color = color == null ? "YELLOW" : color;
        this.syncVersion = syncVersion;
        this.clientUpdatedAt = clientUpdatedAt;
    }

    public boolean isNewerThan(long otherUpdatedAt) {
        return this.clientUpdatedAt >= otherUpdatedAt;
    }

    /** 持久化层回填：整表还原 conflict_backup_json */
    public void setConflictBackups(List<Map<String, Object>> backups) {
        conflictBackups.clear();
        if (backups != null) {
            conflictBackups.addAll(backups);
        }
    }

    public void addConflictBackup(String supersededContent, long supersededAt) {
        Map<String, Object> backup = new LinkedHashMap<>();
        backup.put("noteContent", supersededContent);
        backup.put("clientUpdatedAt", supersededAt);
        backup.put("archivedAt", System.currentTimeMillis());
        conflictBackups.add(backup);
    }

    public String getUuid() { return uuid; }
    public long getUserId() { return userId; }
    public long getBookId() { return bookId; }
    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public int getChapterIndex() { return chapterIndex; }
    public void setChapterIndex(int chapterIndex) { this.chapterIndex = Math.max(1, chapterIndex); }
    public String getLocatorRange() { return locatorRange; }
    public void setLocatorRange(String locatorRange) { this.locatorRange = locatorRange; }
    public String getQuoteText() { return quoteText; }
    public void setQuoteText(String quoteText) { this.quoteText = quoteText; }
    public String getNoteContent() { return noteContent; }
    public void setNoteContent(String noteContent) { this.noteContent = noteContent; }
    public String getColor() { return color; }
    public void setColor(String color) { this.color = color; }
    public List<String> getTags() { return tags; }
    public void setTags(List<String> tags) { this.tags = tags == null ? new ArrayList<>() : new ArrayList<>(tags); }
    public List<Map<String, Object>> getConflictBackups() { return conflictBackups; }
    public boolean isDeleted() { return deleted; }
    public void setDeleted(boolean deleted) { this.deleted = deleted; }
    public long getSyncVersion() { return syncVersion; }
    public void setSyncVersion(long syncVersion) { this.syncVersion = syncVersion; }
    public long getClientUpdatedAt() { return clientUpdatedAt; }
    public void setClientUpdatedAt(long clientUpdatedAt) { this.clientUpdatedAt = clientUpdatedAt; }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("uuid", uuid);
        m.put("userId", userId);
        m.put("bookId", bookId);
        m.put("type", type);
        m.put("chapterIndex", chapterIndex);
        m.put("locatorRange", locatorRange);
        m.put("quoteText", quoteText);
        m.put("noteContent", noteContent);
        m.put("color", color);
        m.put("tags", new ArrayList<>(tags));
        m.put("conflictBackups", new ArrayList<>(conflictBackups));
        m.put("deleted", deleted);
        m.put("syncVersion", syncVersion);
        m.put("clientUpdatedAt", clientUpdatedAt);
        return m;
    }
}
