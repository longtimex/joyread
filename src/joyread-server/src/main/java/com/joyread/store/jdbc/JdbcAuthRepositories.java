package com.joyread.store.jdbc;

import com.joyread.module.auth.User;
import com.joyread.module.auth.UserDevice;
import com.joyread.store.DeviceRepository;
import com.joyread.store.UserRepository;

import java.util.List;
import java.util.Optional;

/**
 * 用户与设备仓储的 MySQL 实现（对应 sys_user / user_device 表）。
 */
public final class JdbcAuthRepositories {

    private JdbcAuthRepositories() {
    }

    private static final String USER_COLUMNS =
            "id, email, password_hash, nickname, role, preference_json, daily_goal_min, avg_reading_cpm, "
                    + "streak_freeze_count, storage_quota_bytes, storage_used_bytes, ai_quota_daily, status";

    private static User mapUser(java.sql.ResultSet rs) throws java.sql.SQLException {
        User u = new User(rs.getLong("id"), rs.getString("email"), rs.getString("password_hash"),
                rs.getString("nickname"), rs.getString("role"));
        String pref = rs.getString("preference_json");
        if (pref != null && !pref.isBlank()) {
            u.setPreferenceJson(pref);
        }
        u.setDailyGoalMin(rs.getInt("daily_goal_min"));
        u.setAvgReadingCpm(rs.getInt("avg_reading_cpm"));
        u.setStreakFreezeCount(rs.getInt("streak_freeze_count"));
        u.setStorageQuotaBytes(rs.getLong("storage_quota_bytes"));
        u.setStorageUsedBytes(rs.getLong("storage_used_bytes"));
        u.setAiQuotaDaily(rs.getInt("ai_quota_daily"));
        u.setActive(rs.getInt("status") == 1);
        return u;
    }

    public static UserRepository users(Db db) {
        return new UserRepository() {
            @Override
            public Optional<User> findById(long id) {
                return db.queryOne("SELECT " + USER_COLUMNS + " FROM sys_user WHERE id = ?", JdbcAuthRepositories::mapUser, id);
            }

            @Override
            public Optional<User> findByEmail(String emailLower) {
                return db.queryOne("SELECT " + USER_COLUMNS + " FROM sys_user WHERE email = ?", JdbcAuthRepositories::mapUser, emailLower);
            }

            @Override
            public boolean existsByEmail(String emailLower) {
                return db.exists("SELECT 1 FROM sys_user WHERE email = ?", emailLower);
            }

            @Override
            public boolean insert(User user) {
                try {
                    if (user.getId() <= 0) {
                        long id = db.insert("INSERT INTO sys_user (email, password_hash, nickname, role, preference_json, "
                                        + "daily_goal_min, avg_reading_cpm, streak_freeze_count, storage_quota_bytes, "
                                        + "storage_used_bytes, ai_quota_daily, status) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                                user.getEmail(), user.getPasswordHash(), user.getNickname(), user.getRole(),
                                user.getPreferenceJson(), user.getDailyGoalMin(), user.getAvgReadingCpm(),
                                user.getStreakFreezeCount(), user.getStorageQuotaBytes(), user.getStorageUsedBytes(),
                                user.getAiQuotaDaily(), user.isActive() ? 1 : 0);
                        user.assignId(id);
                    } else {
                        db.update("INSERT INTO sys_user (" + USER_COLUMNS + ") VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)",
                                user.getId(), user.getEmail(), user.getPasswordHash(), user.getNickname(), user.getRole(),
                                user.getPreferenceJson(), user.getDailyGoalMin(), user.getAvgReadingCpm(),
                                user.getStreakFreezeCount(), user.getStorageQuotaBytes(), user.getStorageUsedBytes(),
                                user.getAiQuotaDaily(), user.isActive() ? 1 : 0);
                    }
                    return true;
                } catch (DuplicateKeyException e) {
                    return false;
                }
            }

            @Override
            public void update(User user) {
                db.update("UPDATE sys_user SET nickname = ?, role = ?, preference_json = ?, daily_goal_min = ?, "
                                + "avg_reading_cpm = ?, streak_freeze_count = ?, storage_quota_bytes = ?, "
                                + "storage_used_bytes = ?, ai_quota_daily = ?, status = ? WHERE id = ?",
                        user.getNickname(), user.getRole(), user.getPreferenceJson(), user.getDailyGoalMin(),
                        user.getAvgReadingCpm(), user.getStreakFreezeCount(), user.getStorageQuotaBytes(),
                        user.getStorageUsedBytes(), user.getAiQuotaDaily(), user.isActive() ? 1 : 0, user.getId());
            }

            @Override
            public List<User> findAll() {
                return db.query("SELECT " + USER_COLUMNS + " FROM sys_user ORDER BY id", JdbcAuthRepositories::mapUser);
            }

            @Override
            public long count() {
                return db.queryLong("SELECT COUNT(*) FROM sys_user");
            }

            @Override
            public void lockForUpdate(long userId) {
                // 必须处于事务内；锁住用户行后，同一用户的设备上限检查才会串行
                db.queryLong("SELECT id FROM sys_user WHERE id = ? FOR UPDATE", userId);
            }
        };
    }

    private static final String DEVICE_COLUMNS =
            "id, user_id, device_id, platform, device_name, current_jti, refresh_token_hash, last_active_at, revoked";

    private static UserDevice mapDevice(java.sql.ResultSet rs) throws java.sql.SQLException {
        UserDevice d = new UserDevice(rs.getLong("id"), rs.getLong("user_id"), rs.getString("device_id"),
                rs.getString("platform"), rs.getString("device_name"),
                rs.getString("current_jti"), rs.getString("refresh_token_hash"));
        d.setLastActiveAt(Db.millis(rs.getTimestamp("last_active_at")));
        d.setRevoked(rs.getInt("revoked") == 1);
        return d;
    }

    public static DeviceRepository devices(Db db) {
        return new DeviceRepository() {
            @Override
            public List<UserDevice> listByUser(long userId) {
                return db.query("SELECT " + DEVICE_COLUMNS + " FROM user_device WHERE user_id = ? ORDER BY last_active_at DESC",
                        JdbcAuthRepositories::mapDevice, userId);
            }

            @Override
            public Optional<UserDevice> findByDeviceId(long userId, String deviceId) {
                return db.queryOne("SELECT " + DEVICE_COLUMNS + " FROM user_device WHERE user_id = ? AND device_id = ?",
                        JdbcAuthRepositories::mapDevice, userId, deviceId);
            }

            @Override
            public Optional<UserDevice> findById(long id) {
                return db.queryOne("SELECT " + DEVICE_COLUMNS + " FROM user_device WHERE id = ?",
                        JdbcAuthRepositories::mapDevice, id);
            }

            @Override
            public void insert(UserDevice device) {
                if (device.getId() <= 0) {
                    long id = db.insert("INSERT INTO user_device (user_id, device_id, platform, device_name, current_jti, "
                                    + "refresh_token_hash, last_active_at, revoked) VALUES (?,?,?,?,?,?,?,?)",
                            device.getUserId(), device.getDeviceId(), device.getPlatform(), device.getDeviceName(),
                            device.getCurrentJti(), device.getRefreshTokenHash(), Db.ts(device.getLastActiveAt()),
                            device.isRevoked() ? 1 : 0);
                    device.assignId(id);
                } else {
                    db.update("INSERT INTO user_device (" + DEVICE_COLUMNS + ") VALUES (?,?,?,?,?,?,?,?,?)",
                            device.getId(), device.getUserId(), device.getDeviceId(), device.getPlatform(),
                            device.getDeviceName(), device.getCurrentJti(), device.getRefreshTokenHash(),
                            Db.ts(device.getLastActiveAt()), device.isRevoked() ? 1 : 0);
                }
            }

            @Override
            public void update(UserDevice device) {
                int rows = db.update("UPDATE user_device SET current_jti = ?, refresh_token_hash = ?, "
                                + "last_active_at = ?, revoked = ? WHERE id = ?",
                        device.getCurrentJti(), device.getRefreshTokenHash(), Db.ts(device.getLastActiveAt()),
                        device.isRevoked() ? 1 : 0, device.getId());
                if (rows == 0) {
                    insert(device);
                }
            }

            @Override
            public List<UserDevice> listActiveByUser(long userId) {
                return db.query("SELECT " + DEVICE_COLUMNS + " FROM user_device WHERE user_id = ? AND revoked = 0 "
                        + "ORDER BY last_active_at DESC", JdbcAuthRepositories::mapDevice, userId);
            }
        };
    }
}
