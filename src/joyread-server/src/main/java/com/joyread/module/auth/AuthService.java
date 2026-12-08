package com.joyread.module.auth;

import com.joyread.common.BizException;
import com.joyread.common.ErrorCode;
import com.joyread.common.JsonUtil;
import com.joyread.common.PasswordHasher;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 账号认证、5 次错密防爆破锁定、在线设备管理（最多 5 台）与个人全量 ZIP 归档服务（FR-01 / UX-01 / UX-05）
 */
public class AuthService {
    private static final int MAX_LOGIN_FAILS = 5;
    private static final long LOCK_DURATION_MS = 15L * 60 * 1000;
    private static final int MAX_ACTIVE_DEVICES = 5;

    private final JwtTokenProvider jwtProvider;
    private final AtomicLong userIdGen = new AtomicLong(100);
    private final AtomicLong deviceIdGen = new AtomicLong(1);
    private final Map<Long, User> usersById = new ConcurrentHashMap<>();
    private final Map<String, User> usersByEmail = new ConcurrentHashMap<>();
    private final Map<Long, List<UserDevice>> devicesByUser = new ConcurrentHashMap<>();
    private final Map<String, FailRecord> loginFailures = new ConcurrentHashMap<>();
    private Consumer<Long> coldStartHook;

    private static final class FailRecord {
        int count;
        long lockUntil;
    }

    public AuthService(JwtTokenProvider jwtProvider) {
        this.jwtProvider = jwtProvider;
    }

    public void setColdStartHook(Consumer<Long> coldStartHook) {
        this.coldStartHook = coldStartHook;
    }

    public User seedUser(long fixedId, String email, String rawPassword, String nickname, String role) {
        String key = email.trim().toLowerCase(Locale.ROOT);
        User u = new User(fixedId, key, PasswordHasher.hashPassword(rawPassword), nickname, role);
        usersById.put(u.getId(), u);
        usersByEmail.put(key, u);
        return u;
    }

    public Map<String, Object> register(String email, String rawPassword, String nickname, String deviceId, String platform, String deviceName) {
        validateEmailAndPassword(email, rawPassword);
        String key = email.trim().toLowerCase(Locale.ROOT);
        if (usersByEmail.containsKey(key)) {
            throw new BizException(ErrorCode.DUPLICATE_EMAIL);
        }
        long id = userIdGen.incrementAndGet();
        User user = new User(id, key, PasswordHasher.hashPassword(rawPassword),
                (nickname == null || nickname.isBlank()) ? key.split("@")[0] : nickname.trim(), "USER");
        usersById.put(id, user);
        usersByEmail.put(key, user);

        // UX-01: 3分钟零门槛冷启动，自动预置公版经典试读书与示例闪卡
        if (coldStartHook != null) {
            coldStartHook.accept(user.getId());
        }
        return issueSession(user, deviceId, platform, deviceName);
    }

    public Map<String, Object> login(String email, String rawPassword, String deviceId, String platform, String deviceName) {
        if (email == null || rawPassword == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "邮箱与密码不能为空");
        }
        String key = email.trim().toLowerCase(Locale.ROOT);
        checkBruteForceLock(key);

        User user = usersByEmail.get(key);
        if (user == null || !PasswordHasher.verifyPassword(rawPassword, user.getPasswordHash())) {
            recordLoginFailure(key);
            throw new BizException(ErrorCode.INVALID_CREDENTIALS);
        }
        if (!user.isActive()) {
            throw new BizException(ErrorCode.ACCOUNT_BANNED);
        }
        loginFailures.remove(key);
        return issueSession(user, deviceId, platform, deviceName);
    }

    public Map<String, Object> refresh(String refreshToken) {
        JwtTokenProvider.TokenClaims claims = jwtProvider.verify(refreshToken, "REFRESH");
        User user = getUserOrThrow(claims.userId());
        if (!user.isActive()) {
            throw new BizException(ErrorCode.ACCOUNT_BANNED);
        }
        List<UserDevice> devices = devicesByUser.getOrDefault(user.getId(), List.of());
        UserDevice matched = devices.stream()
                .filter(d -> d.getDeviceId().equals(claims.deviceId()) && !d.isRevoked())
                .findFirst()
                .orElseThrow(() -> new BizException(ErrorCode.DEVICE_REVOKED));
        JwtTokenProvider.TokenPair pair = jwtProvider.generateTokenPair(user, matched.getDeviceId());
        matched.setCurrentJti(pair.jti());
        matched.setRefreshTokenHash(PasswordHasher.sha256Hex(pair.refreshToken().getBytes(StandardCharsets.UTF_8)));
        matched.touch();
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("accessToken", pair.accessToken());
        res.put("refreshToken", pair.refreshToken());
        res.put("expiresIn", pair.expiresInSeconds());
        return res;
    }

    public List<Map<String, Object>> listDevices(long userId) {
        return devicesByUser.getOrDefault(userId, List.of()).stream()
                .map(UserDevice::toMap)
                .toList();
    }

    public void revokeDevice(long userId, long deviceRecordId) {
        List<UserDevice> devices = devicesByUser.getOrDefault(userId, List.of());
        UserDevice target = devices.stream()
                .filter(d -> d.getId() == deviceRecordId && d.getUserId() == userId)
                .findFirst()
                .orElseThrow(() -> new BizException(ErrorCode.ENTITY_NOT_FOUND, "设备记录不存在"));
        target.setRevoked(true);
        jwtProvider.revokeJti(target.getCurrentJti(), 7200_000L);
        jwtProvider.revokeJti(target.getCurrentJti() + "-r", 604800_000L);
    }

    public User updatePreference(long userId, String preferenceJson, Integer dailyGoalMin, String nickname) {
        User u = getUserOrThrow(userId);
        if (preferenceJson != null && !preferenceJson.isBlank()) u.setPreferenceJson(preferenceJson);
        if (dailyGoalMin != null && dailyGoalMin >= 5 && dailyGoalMin <= 600) u.setDailyGoalMin(dailyGoalMin);
        if (nickname != null && !nickname.isBlank()) u.setNickname(nickname.trim());
        return u;
    }

    /** UX-01 增强：获取结构化跨端阅读偏好配置（主题/字号/行距/护眼定时/白噪音/无障碍） */
    public Map<String, Object> getStructuredPreferences(long userId) {
        User u = getUserOrThrow(userId);
        Map<String, Object> prefs = new LinkedHashMap<>();
        prefs.put("theme", "paper");
        prefs.put("fontSize", 16);
        prefs.put("lineHeight", 1.85);
        prefs.put("fontFamily", "Noto Serif SC, Songti SC, serif");
        prefs.put("dyslexiaFriendly", false);
        prefs.put("dualColumn", false);
        prefs.put("eyeCareMinutes", 45);
        prefs.put("ambienceSound", "off");
        try {
            Map<String, Object> saved = JsonUtil.parseObject(u.getPreferenceJson());
            if (saved != null) prefs.putAll(saved);
        } catch (Exception ignored) {
        }
        prefs.put("dailyGoalMin", u.getDailyGoalMin());
        return prefs;
    }

    /** UX-01 增强：安全校验并云端持久化跨端阅读偏好，实现 Web 与 Android 视觉/无障碍设置无缝同步 */
    public Map<String, Object> updateStructuredPreferences(long userId, Map<String, Object> patch) {
        User u = getUserOrThrow(userId);
        Map<String, Object> merged = getStructuredPreferences(userId);
        if (patch != null) {
            if (patch.containsKey("theme")) {
                String t = String.valueOf(patch.get("theme")).toLowerCase(Locale.ROOT);
                if (Set.of("day", "paper", "sepia", "dark", "oled").contains(t)) merged.put("theme", t);
            }
            if (patch.containsKey("fontSize")) {
                int fs = Math.max(12, Math.min(32, JsonUtil.intVal(patch, "fontSize", 16)));
                merged.put("fontSize", fs);
            }
            if (patch.containsKey("lineHeight")) {
                double lh = Math.max(1.3, Math.min(2.5, JsonUtil.doubleVal(patch, "lineHeight", 1.85)));
                merged.put("lineHeight", Math.round(lh * 100.0) / 100.0);
            }
            if (patch.containsKey("fontFamily")) {
                String ff = JsonUtil.str(patch, "fontFamily", "").trim();
                if (!ff.isEmpty() && ff.length() <= 80) merged.put("fontFamily", ff);
            }
            if (patch.containsKey("dyslexiaFriendly")) {
                merged.put("dyslexiaFriendly", JsonUtil.boolVal(patch, "dyslexiaFriendly", false));
            }
            if (patch.containsKey("dualColumn")) {
                merged.put("dualColumn", JsonUtil.boolVal(patch, "dualColumn", false));
            }
            if (patch.containsKey("eyeCareMinutes")) {
                int ec = Math.max(15, Math.min(120, JsonUtil.intVal(patch, "eyeCareMinutes", 45)));
                merged.put("eyeCareMinutes", ec);
            }
            if (patch.containsKey("ambienceSound")) {
                String snd = String.valueOf(patch.get("ambienceSound")).toLowerCase(Locale.ROOT);
                if (Set.of("off", "rain", "cafe", "library").contains(snd)) merged.put("ambienceSound", snd);
            }
            if (patch.containsKey("dailyGoalMin")) {
                int goal = Math.max(5, Math.min(600, JsonUtil.intVal(patch, "dailyGoalMin", u.getDailyGoalMin())));
                u.setDailyGoalMin(goal);
                merged.put("dailyGoalMin", goal);
            }
        }
        Map<String, Object> toStore = new LinkedHashMap<>(merged);
        toStore.remove("dailyGoalMin");
        u.setPreferenceJson(JsonUtil.stringify(toStore));
        return merged;
    }

    /** FR-01-4 & UX-05: 一键将用户个人资料、笔记与书单打包为标准 ZIP 归档 */
    public byte[] exportUserArchiveZip(long userId, String notesMarkdown, Map<String, Object> fullDataSnapshot) {
        User u = getUserOrThrow(userId);
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream();
             ZipOutputStream zos = new ZipOutputStream(baos, StandardCharsets.UTF_8)) {
            writeZipEntry(zos, "profile.json", JsonUtil.stringify(u.toPublicMap()));
            writeZipEntry(zos, "notes_export.md", notesMarkdown == null ? "# 悦读云个人笔记\n" : notesMarkdown);
            writeZipEntry(zos, "joyread_snapshot.json", JsonUtil.stringify(fullDataSnapshot));
            zos.finish();
            return baos.toByteArray();
        } catch (Exception e) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "归档打包失败: " + e.getMessage());
        }
    }

    public User getUserOrThrow(long userId) {
        User u = usersById.get(userId);
        if (u == null) throw new BizException(ErrorCode.ENTITY_NOT_FOUND, "用户不存在");
        return u;
    }

    public Collection<User> getAllUsers() {
        return usersById.values();
    }

    public JwtTokenProvider getJwtProvider() {
        return jwtProvider;
    }

    private Map<String, Object> issueSession(User user, String deviceId, String platform, String deviceName) {
        String devId = (deviceId == null || deviceId.isBlank()) ? "web-" + UUID.randomUUID().toString().substring(0, 8) : deviceId;
        String plat = (platform == null || platform.isBlank()) ? "WEB" : platform.toUpperCase(Locale.ROOT);
        String devName = (deviceName == null || deviceName.isBlank()) ? plat + "-Client" : deviceName;

        List<UserDevice> devices = devicesByUser.computeIfAbsent(user.getId(), k -> new ArrayList<>());
        synchronized (devices) {
            Optional<UserDevice> existing = devices.stream().filter(d -> d.getDeviceId().equals(devId)).findFirst();
            JwtTokenProvider.TokenPair pair = jwtProvider.generateTokenPair(user, devId);
            String rtHash = PasswordHasher.sha256Hex(pair.refreshToken().getBytes(StandardCharsets.UTF_8));
            if (existing.isPresent()) {
                UserDevice d = existing.get();
                d.setRevoked(false);
                d.setCurrentJti(pair.jti());
                d.setRefreshTokenHash(rtHash);
                d.touch();
            } else {
                long activeCount = devices.stream().filter(d -> !d.isRevoked()).count();
                if (activeCount >= MAX_ACTIVE_DEVICES) {
                    // 自动淘汰最久未活跃的旧设备令牌
                    devices.stream().filter(d -> !d.isRevoked())
                            .min(Comparator.comparingLong(UserDevice::getLastActiveAt))
                            .ifPresent(oldest -> {
                                oldest.setRevoked(true);
                                jwtProvider.revokeJti(oldest.getCurrentJti(), 7200_000L);
                            });
                }
                devices.add(new UserDevice(deviceIdGen.incrementAndGet(), user.getId(), devId, plat, devName, pair.jti(), rtHash));
            }
            Map<String, Object> res = new LinkedHashMap<>();
            res.put("accessToken", pair.accessToken());
            res.put("refreshToken", pair.refreshToken());
            res.put("expiresIn", pair.expiresInSeconds());
            res.put("deviceId", devId);
            res.put("user", user.toPublicMap());
            return res;
        }
    }

    private void checkBruteForceLock(String emailKey) {
        FailRecord rec = loginFailures.get(emailKey);
        if (rec != null && rec.lockUntil > System.currentTimeMillis()) {
            throw new BizException(ErrorCode.ACCOUNT_LOCKED);
        }
    }

    private void recordLoginFailure(String emailKey) {
        FailRecord rec = loginFailures.computeIfAbsent(emailKey, k -> new FailRecord());
        synchronized (rec) {
            if (rec.lockUntil > 0 && rec.lockUntil <= System.currentTimeMillis()) {
                rec.count = 0;
                rec.lockUntil = 0;
            }
            rec.count++;
            if (rec.count >= MAX_LOGIN_FAILS) {
                rec.lockUntil = System.currentTimeMillis() + LOCK_DURATION_MS;
            }
        }
    }

    private void validateEmailAndPassword(String email, String rawPassword) {
        if (email == null || !email.matches("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")) {
            throw new BizException(ErrorCode.BAD_REQUEST, "邮箱格式不正确");
        }
        if (rawPassword == null || rawPassword.length() < 8 || rawPassword.length() > 32
                || !rawPassword.matches(".*[A-Za-z].*") || !rawPassword.matches(".*[0-9].*")) {
            throw new BizException(ErrorCode.BAD_REQUEST, "密码需为 8~32 位且同时包含字母与数字");
        }
    }

    private void writeZipEntry(ZipOutputStream zos, String name, String content) throws Exception {
        zos.putNextEntry(new ZipEntry(name));
        zos.write(content.getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
    }
}
