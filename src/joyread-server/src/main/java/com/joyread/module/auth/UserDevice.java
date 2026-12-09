package com.joyread.module.auth;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 在线登录设备实体（对应 user_device 表，支持最多 5 台设备及强制踢出下线）
 */
public class UserDevice {
    private long id;
    private final long userId;
    private final String deviceId;
    private final String platform;
    private final String deviceName;
    private String currentJti;
    private String refreshTokenHash;
    private long lastActiveAt;
    private boolean revoked;

    public UserDevice(long id, long userId, String deviceId, String platform, String deviceName, String currentJti, String refreshTokenHash) {
        this.id = id;
        this.userId = userId;
        this.deviceId = deviceId;
        this.platform = platform;
        this.deviceName = deviceName;
        this.currentJti = currentJti;
        this.refreshTokenHash = refreshTokenHash;
        this.lastActiveAt = System.currentTimeMillis();
        this.revoked = false;
    }

    /** 持久化层回填：插入后由数据库自增主键赋值（业务代码请勿调用）。 */
    public void assignId(long id) { this.id = id; }

    public long getId() { return id; }
    public long getUserId() { return userId; }
    public String getDeviceId() { return deviceId; }
    public String getPlatform() { return platform; }
    public String getDeviceName() { return deviceName; }
    public String getCurrentJti() { return currentJti; }
    public void setCurrentJti(String currentJti) { this.currentJti = currentJti; }
    public String getRefreshTokenHash() { return refreshTokenHash; }
    public void setRefreshTokenHash(String refreshTokenHash) { this.refreshTokenHash = refreshTokenHash; }
    public long getLastActiveAt() { return lastActiveAt; }
    public void touch() { this.lastActiveAt = System.currentTimeMillis(); }
    /** 持久化层回填：从 user_device.last_active_at 还原 */
    public void setLastActiveAt(long lastActiveAt) { this.lastActiveAt = lastActiveAt; }
    public boolean isRevoked() { return revoked; }
    public void setRevoked(boolean revoked) { this.revoked = revoked; }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("deviceId", deviceId);
        m.put("platform", platform);
        m.put("deviceName", deviceName);
        m.put("lastActiveAt", lastActiveAt);
        m.put("revoked", revoked);
        return m;
    }
}
