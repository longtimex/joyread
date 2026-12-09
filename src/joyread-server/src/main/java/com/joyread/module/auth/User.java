package com.joyread.module.auth;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 用户实体类（对齐 SDS 3.4 精化类设计及 sys_user 表）
 */
public class User {
    private long id;
    private String email;
    private String passwordHash;
    private volatile String nickname;
    private volatile String role = "USER";
    private volatile String preferenceJson = "{\"theme\":\"paper\",\"fontSize\":16,\"lineHeight\":1.85}";
    private volatile int dailyGoalMin = 30;
    private volatile int avgReadingCpm = 350;
    private volatile int streakFreezeCount = 1;
    private volatile long storageQuotaBytes = 2L * 1024 * 1024 * 1024;
    private volatile long storageUsedBytes = 0L;
    private volatile int aiQuotaDaily = 30;
    private volatile boolean active = true;
    private final long createdAt = System.currentTimeMillis();

    public User(long id, String email, String passwordHash, String nickname, String role) {
        this.id = id;
        this.email = email;
        this.passwordHash = passwordHash;
        this.nickname = nickname;
        this.role = role == null ? "USER" : role;
    }

    /** 指数移动平均更新个人读速 (字/分钟) */
    public synchronized void updateReadingSpeed(int sessionCpm) {
        if (sessionCpm < 60 || sessionCpm > 1800) {
            return;
        }
        this.avgReadingCpm = (int) Math.round(0.8 * this.avgReadingCpm + 0.2 * sessionCpm);
    }

    /** 持久化层回填：插入后由数据库自增主键赋值（业务代码请勿调用）。 */
    public void assignId(long id) { this.id = id; }

    public long getId() { return id; }
    public String getEmail() { return email; }
    public String getPasswordHash() { return passwordHash; }
    public String getNickname() { return nickname; }
    public void setNickname(String nickname) { this.nickname = nickname; }
    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
    public String getPreferenceJson() { return preferenceJson; }
    public void setPreferenceJson(String preferenceJson) { this.preferenceJson = preferenceJson; }
    public int getDailyGoalMin() { return dailyGoalMin; }
    public void setDailyGoalMin(int dailyGoalMin) { this.dailyGoalMin = dailyGoalMin; }
    public int getAvgReadingCpm() { return avgReadingCpm; }
    public void setAvgReadingCpm(int avgReadingCpm) { this.avgReadingCpm = avgReadingCpm; }
    public int getStreakFreezeCount() { return streakFreezeCount; }
    public void setStreakFreezeCount(int streakFreezeCount) { this.streakFreezeCount = streakFreezeCount; }
    public long getStorageQuotaBytes() { return storageQuotaBytes; }
    public void setStorageQuotaBytes(long storageQuotaBytes) { this.storageQuotaBytes = storageQuotaBytes; }
    public long getStorageUsedBytes() { return storageUsedBytes; }
    public void setStorageUsedBytes(long storageUsedBytes) { this.storageUsedBytes = storageUsedBytes; }
    public int getAiQuotaDaily() { return aiQuotaDaily; }
    public void setAiQuotaDaily(int aiQuotaDaily) { this.aiQuotaDaily = aiQuotaDaily; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public long getCreatedAt() { return createdAt; }

    public Map<String, Object> toPublicMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("email", email);
        m.put("nickname", nickname);
        m.put("role", role);
        m.put("preferenceJson", preferenceJson);
        m.put("dailyGoalMin", dailyGoalMin);
        m.put("avgReadingCpm", avgReadingCpm);
        m.put("streakFreezeCount", streakFreezeCount);
        m.put("storageQuotaBytes", storageQuotaBytes);
        m.put("storageUsedBytes", storageUsedBytes);
        m.put("aiQuotaDaily", aiQuotaDaily);
        m.put("active", active);
        return m;
    }
}
