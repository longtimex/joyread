package com.joyread.module.club;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 防剧透共读章节想法实体（对应 club_post 表）
 */
public class ClubPost {
    public enum AuditStatus { APPROVED, PENDING, REJECTED }

    private long id;
    private final long clubId;
    private final long userId;
    private final String authorNickname;
    private final int unlockChapterIndex;
    private final double unlockProgress;
    private final String quoteText;
    private final String content;
    private int likeCount;
    private boolean pinned;
    private AuditStatus auditStatus = AuditStatus.APPROVED;
    private final long createdAt;

    public ClubPost(long id, long clubId, long userId, String authorNickname,
                    int unlockChapterIndex, double unlockProgress, String quoteText, String content) {
        this(id, clubId, userId, authorNickname, unlockChapterIndex, unlockProgress, quoteText, content,
                System.currentTimeMillis());
    }

    /** 持久化层回填构造：保留数据库中的 created_at，避免重启后 feed 排序错乱 */
    public ClubPost(long id, long clubId, long userId, String authorNickname,
                    int unlockChapterIndex, double unlockProgress, String quoteText, String content,
                    long createdAt) {
        this.id = id;
        this.clubId = clubId;
        this.userId = userId;
        this.authorNickname = authorNickname;
        this.unlockChapterIndex = Math.max(1, unlockChapterIndex);
        this.unlockProgress = unlockProgress;
        this.quoteText = quoteText == null ? "" : quoteText;
        this.content = content;
        this.createdAt = createdAt;
    }

    /** 持久化层回填：插入后由数据库自增主键赋值（业务代码请勿调用）。 */
    public void assignId(long id) { this.id = id; }

    public long getId() { return id; }
    public long getClubId() { return clubId; }
    public long getUserId() { return userId; }
    public String getAuthorNickname() { return authorNickname; }
    public int getUnlockChapterIndex() { return unlockChapterIndex; }
    public double getUnlockProgress() { return unlockProgress; }
    public String getQuoteText() { return quoteText; }
    public String getContent() { return content; }
    public int getLikeCount() { return likeCount; }
    public void incrementLike() { this.likeCount++; }
    /** 持久化层回填点赞数 */
    public void setLikeCount(int likeCount) { this.likeCount = likeCount; }
    public boolean isPinned() { return pinned; }
    public void setPinned(boolean pinned) { this.pinned = pinned; }
    public AuditStatus getAuditStatus() { return auditStatus; }
    public void setAuditStatus(AuditStatus auditStatus) { this.auditStatus = auditStatus; }
    public long getCreatedAt() { return createdAt; }

    public Map<String, Object> toDto(boolean spoilerMasked) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("clubId", clubId);
        m.put("userId", userId);
        m.put("authorNickname", authorNickname);
        m.put("unlockChapterIndex", unlockChapterIndex);
        m.put("unlockProgress", unlockProgress);
        m.put("spoilerMasked", spoilerMasked);
        // 服务端级防剧透脱敏：超前章节绝不在列表接口下发明文
        m.put("quoteText", spoilerMasked ? null : quoteText);
        m.put("content", spoilerMasked ? null : content);
        m.put("unlockHint", spoilerMasked ? ("读至第 " + unlockChapterIndex + " 章自动解锁") : null);
        m.put("likeCount", likeCount);
        m.put("pinned", pinned);
        m.put("auditStatus", auditStatus.name());
        m.put("createdAt", createdAt);
        return m;
    }
}
