package com.joyread.module.club;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 防剧透共读小组实体（对应 reading_club 与 club_member 表）
 */
public class ReadingClub {
    private long id;
    private final String name;
    private final String description;
    private final long hostUserId;
    private final long bookId;
    private final String inviteCode;
    private final boolean spoilerGuardEnabled;
    private final Set<Long> memberUserIds = ConcurrentHashMap.newKeySet();

    public ReadingClub(long id, String name, String description, long hostUserId, long bookId,
                       String inviteCode, boolean spoilerGuardEnabled) {
        this.id = id;
        this.name = name;
        this.description = description == null ? "" : description;
        this.hostUserId = hostUserId;
        this.bookId = bookId;
        this.inviteCode = inviteCode;
        this.spoilerGuardEnabled = spoilerGuardEnabled;
        this.memberUserIds.add(hostUserId);
    }

    /** 持久化层回填：插入后由数据库自增主键赋值（业务代码请勿调用）。 */
    public void assignId(long id) { this.id = id; }

    public long getId() { return id; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public long getHostUserId() { return hostUserId; }
    public long getBookId() { return bookId; }
    public String getInviteCode() { return inviteCode; }
    public boolean isSpoilerGuardEnabled() { return spoilerGuardEnabled; }
    public Set<Long> getMemberUserIds() { return memberUserIds; }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("name", name);
        m.put("description", description);
        m.put("hostUserId", hostUserId);
        m.put("bookId", bookId);
        m.put("inviteCode", inviteCode);
        m.put("spoilerGuardEnabled", spoilerGuardEnabled);
        m.put("memberCount", memberUserIds.size());
        return m;
    }
}
