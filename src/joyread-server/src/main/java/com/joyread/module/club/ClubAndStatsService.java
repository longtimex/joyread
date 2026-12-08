package com.joyread.module.club;

import com.joyread.common.BizException;
import com.joyread.common.DomainEventBus;
import com.joyread.common.ErrorCode;
import com.joyread.module.auth.AuthService;
import com.joyread.module.auth.User;
import com.joyread.module.sync.SyncEngine;

import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 防剧透共读社区、有效阅读统计、成就徽章与连胜保护卡调度服务（FR-06）
 */
public class ClubAndStatsService {
    private static final int MAX_CLUB_MEMBERS = 100;

    private final AuthService authService;
    private final SyncEngine syncEngine;
    private final SpoilerFilter spoilerFilter = new SpoilerFilter();

    private final AtomicLong clubIdGen = new AtomicLong(500);
    private final AtomicLong postIdGen = new AtomicLong(1);

    private final Map<Long, ReadingClub> clubsById = new ConcurrentHashMap<>();
    private final Map<String, ReadingClub> clubsByCode = new ConcurrentHashMap<>();
    private final Map<Long, List<ClubPost>> postsByClub = new ConcurrentHashMap<>();
    private final Map<Long, ClubPost> postsById = new ConcurrentHashMap<>();

    // key: userId + ":" + LocalDate
    private final Map<String, DailyStat> dailyStats = new ConcurrentHashMap<>();
    private final Map<Long, Map<String, Map<String, Object>>> badgesByUser = new ConcurrentHashMap<>();
    private final Map<Long, Integer> pomodoroCountsByUser = new ConcurrentHashMap<>();

    public static final class DailyStat {
        final long userId;
        final LocalDate date;
        int durationSeconds;
        int cardsReviewed;
        boolean goalAchieved;
        boolean usedStreakFreeze;

        DailyStat(long userId, LocalDate date) {
            this.userId = userId;
            this.date = date;
        }

        Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("date", date.toString());
            m.put("durationSeconds", durationSeconds);
            m.put("cardsReviewed", cardsReviewed);
            m.put("goalAchieved", goalAchieved);
            m.put("usedStreakFreeze", usedStreakFreeze);
            return m;
        }
    }

    public ClubAndStatsService(AuthService authService, SyncEngine syncEngine, DomainEventBus eventBus) {
        this.authService = authService;
        this.syncEngine = syncEngine;
        // 监听领域事件，异步解耦成就徽章与每日复习计数
        eventBus.subscribe(DomainEventBus.CardReviewedEvent.class, evt -> {
            DailyStat st = getOrCreateStat(evt.userId(), LocalDate.now());
            st.cardsReviewed++;
            unlockBadge(evt.userId(), "FIRST_REVIEW", "初识间隔记忆");
        });
        eventBus.subscribe(DomainEventBus.ProgressUpdatedEvent.class, evt ->
                unlockBadge(evt.userId(), "FIRST_READ", "初遇书香"));
    }

    public ReadingClub createClub(long hostUserId, long bookId, String name, String desc, boolean spoilerGuardEnabled) {
        if (name == null || name.isBlank()) throw new BizException(ErrorCode.BAD_REQUEST, "共读小组名称不能为空");
        long id = clubIdGen.incrementAndGet();
        String code = "JR" + String.format("%04d", (int) (id % 10000));
        ReadingClub club = new ReadingClub(id, name.trim(), desc, hostUserId, bookId, code, spoilerGuardEnabled);
        clubsById.put(id, club);
        clubsByCode.put(code, club);
        postsByClub.put(id, Collections.synchronizedList(new ArrayList<>()));
        unlockBadge(hostUserId, "CLUB_HOST", "共读领航员");
        return club;
    }

    public ReadingClub joinClubByCode(long userId, String inviteCode) {
        ReadingClub club = clubsByCode.get(inviteCode == null ? "" : inviteCode.trim().toUpperCase(Locale.ROOT));
        if (club == null) throw new BizException(ErrorCode.CLUB_NOT_FOUND);
        if (!club.getMemberUserIds().contains(userId) && club.getMemberUserIds().size() >= MAX_CLUB_MEMBERS) {
            throw new BizException(ErrorCode.CLUB_FULL);
        }
        club.getMemberUserIds().add(userId);
        return club;
    }

    public ClubPost publishPost(long userId, long clubId, String quoteText, String content, Integer explicitChapter) {
        ReadingClub club = requireClub(clubId);
        if (!club.getMemberUserIds().contains(userId)) {
            throw new BizException(ErrorCode.FORBIDDEN, "请先加入该共读小组");
        }
        spoilerFilter.checkSensitiveWords(content);
        spoilerFilter.checkSensitiveWords(quoteText);
        User user = authService.getUserOrThrow(userId);
        int chapter = explicitChapter != null ? explicitChapter : Math.max(1, syncEngine.getCurrentChapter(userId, club.getBookId()));
        ClubPost post = new ClubPost(postIdGen.incrementAndGet(), clubId, userId, user.getNickname(),
                chapter, chapter * 10.0, quoteText, content);
        postsByClub.computeIfAbsent(clubId, k -> Collections.synchronizedList(new ArrayList<>())).add(post);
        postsById.put(post.getId(), post);
        return post;
    }

    public List<Map<String, Object>> listClubPosts(long viewerUserId, long clubId) {
        ReadingClub club = requireClub(clubId);
        int viewerChapter = syncEngine.getCurrentChapter(viewerUserId, club.getBookId());
        List<ClubPost> raw = postsByClub.getOrDefault(clubId, List.of());
        return spoilerFilter.filterFeed(raw, viewerUserId, viewerChapter, club.isSpoilerGuardEnabled());
    }

    public Map<String, Object> revealSingleSpoilerPost(long viewerUserId, long clubId, long postId) {
        requireClub(clubId);
        ClubPost post = postsById.get(postId);
        if (post == null || post.getClubId() != clubId || post.getAuditStatus() != ClubPost.AuditStatus.APPROVED) {
            throw new BizException(ErrorCode.ENTITY_NOT_FOUND, "想法帖不存在或已下架");
        }
        return post.toDto(false);
    }

    /** FR-06-3: 上报阅读心跳（单次停留超过 3 分钟异常挂机样本自动封顶，同步更新平滑读速） */
    public Map<String, Object> recordReadingHeartbeat(long userId, int deltaSeconds, int wordsRead, LocalDate date) {
        User user = authService.getUserOrThrow(userId);
        int validSeconds = Math.max(0, Math.min(deltaSeconds, 180)); // BR-25: 超过 3 分钟无交互不累计挂机时长
        DailyStat st = getOrCreateStat(userId, date == null ? LocalDate.now() : date);
        st.durationSeconds += validSeconds;
        if (st.durationSeconds >= user.getDailyGoalMin() * 60) {
            st.goalAchieved = true;
        }
        if (validSeconds >= 10 && wordsRead > 0) {
            int sessionCpm = (int) Math.round(wordsRead * 60.0 / validSeconds);
            user.updateReadingSpeed(sessionCpm);
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("todayDurationSeconds", st.durationSeconds);
        res.put("goalAchieved", st.goalAchieved);
        res.put("avgReadingCpm", user.getAvgReadingCpm());
        return res;
    }

    /** FR-06-4: 凌晨定时任务执行连胜保护卡自动抵扣，防止偶发断签导致连续打卡归零 */
    public boolean applyStreakFreezeIfMissed(long userId, LocalDate missedDate) {
        User user = authService.getUserOrThrow(userId);
        DailyStat st = getOrCreateStat(userId, missedDate);
        if (st.goalAchieved || st.usedStreakFreeze) return false;
        if (user.getStreakFreezeCount() > 0) {
            user.setStreakFreezeCount(user.getStreakFreezeCount() - 1);
            st.usedStreakFreeze = true;
            return true;
        }
        return false;
    }

    public int calculateCurrentStreak(long userId, LocalDate today) {
        int streak = 0;
        LocalDate d = today == null ? LocalDate.now() : today;
        while (true) {
            DailyStat st = dailyStats.get(userId + ":" + d);
            if (st != null && (st.goalAchieved || st.usedStreakFreeze)) {
                streak++;
                d = d.minusDays(1);
            } else {
                break;
            }
        }
        return streak;
    }

    public Map<String, Object> getDashboard(long userId, LocalDate today) {
        LocalDate d = today == null ? LocalDate.now() : today;
        User user = authService.getUserOrThrow(userId);
        List<Map<String, Object>> heatmap = dailyStats.values().stream()
                .filter(s -> s.userId == userId)
                .sorted(Comparator.comparing(s -> s.date))
                .map(DailyStat::toMap)
                .toList();
        int totalSec = dailyStats.values().stream().filter(s -> s.userId == userId).mapToInt(s -> s.durationSeconds).sum();
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("totalDurationSeconds", totalSec);
        res.put("currentStreakDays", calculateCurrentStreak(userId, d));
        res.put("streakFreezeRemaining", user.getStreakFreezeCount());
        res.put("avgReadingCpm", user.getAvgReadingCpm());
        res.put("badges", listBadges(userId));
        res.put("heatmap", heatmap);
        return res;
    }

    /** FR-07 / UX-05 体验增强：生成温情无焦虑的个人周度阅读洞察报告 */
    public Map<String, Object> getWeeklyDigest(long userId, LocalDate today) {
        LocalDate end = today == null ? LocalDate.now() : today;
        LocalDate start = end.minusDays(6);
        User user = authService.getUserOrThrow(userId);
        int weekSec = 0;
        int activeDays = 0;
        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            DailyStat st = dailyStats.get(userId + ":" + d);
            if (st != null && st.durationSeconds > 0) {
                weekSec += st.durationSeconds;
                activeDays++;
            }
        }
        int weekMinutes = (int) Math.round(weekSec / 60.0);
        int avgDailyMin = activeDays == 0 ? 0 : (int) Math.round(weekMinutes / (double) activeDays);
        int streak = calculateCurrentStreak(userId, end);
        String encouragement;
        if (weekMinutes >= user.getDailyGoalMin() * 5) {
            encouragement = "本周阅读节奏极佳，已稳定建立心流习惯，记得配合 SM-2 闪卡巩固核心收获！";
        } else if (activeDays >= 3) {
            encouragement = "保持稳步阅读就是最好的积累，碎片时间打开前情回顾即可零阻力续读。";
        } else {
            encouragement = "忙碌的一周也别焦虑，哪怕每晚精读 10 分钟或使用连读冰冻卡，也能温柔延续书香。";
        }
        Map<String, Object> digest = new LinkedHashMap<>();
        digest.put("periodStart", start.toString());
        digest.put("periodEnd", end.toString());
        digest.put("weeklyMinutes", weekMinutes);
        digest.put("activeDays", activeDays);
        digest.put("avgActiveDayMinutes", avgDailyMin);
        digest.put("currentStreakDays", streak);
        digest.put("avgReadingCpm", user.getAvgReadingCpm());
        digest.put("streakFreezeRemaining", user.getStreakFreezeCount());
        digest.put("encouragement", encouragement);
        return digest;
    }

    /** 体验增强：完成阅读番茄钟专注计时（累计专注次数、计入有效阅读时长并在满 3 次时解锁「专注达人」徽章） */
    public Map<String, Object> completePomodoroSession(long userId, int focusMinutes, LocalDate date) {
        User user = authService.getUserOrThrow(userId);
        int clampedMin = Math.max(5, Math.min(90, focusMinutes));
        DailyStat st = getOrCreateStat(userId, date == null ? LocalDate.now() : date);
        st.durationSeconds += clampedMin * 60;
        if (st.durationSeconds >= user.getDailyGoalMin() * 60) {
            st.goalAchieved = true;
        }
        int totalPomodoros = pomodoroCountsByUser.merge(userId, 1, Integer::sum);
        boolean unlockedBadge = false;
        if (totalPomodoros >= 3) {
            Map<String, Map<String, Object>> userBadges = badgesByUser.computeIfAbsent(userId, k -> new ConcurrentHashMap<>());
            if (!userBadges.containsKey("FOCUS_MASTER")) {
                Map<String, Object> badge = new LinkedHashMap<>();
                badge.put("code", "FOCUS_MASTER");
                badge.put("name", "专注达人");
                badge.put("description", "累计完成 3 次番茄钟深度沉浸阅读");
                badge.put("awardedAt", System.currentTimeMillis());
                userBadges.put("FOCUS_MASTER", badge);
                unlockedBadge = true;
            }
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("creditedMinutes", clampedMin);
        res.put("todayDurationSeconds", st.durationSeconds);
        res.put("goalAchieved", st.goalAchieved);
        res.put("totalPomodoros", totalPomodoros);
        res.put("unlockedFocusBadge", unlockedBadge);
        return res;
    }

    public List<Map<String, Object>> listBadges(long userId) {
        return new ArrayList<>(badgesByUser.getOrDefault(userId, Map.of()).values());
    }

    public ClubPost moderatePost(long postId, ClubPost.AuditStatus newStatus) {
        ClubPost post = postsById.get(postId);
        if (post == null) throw new BizException(ErrorCode.ENTITY_NOT_FOUND, "帖子不存在");
        post.setAuditStatus(newStatus);
        return post;
    }

    public ReadingClub requireClub(long clubId) {
        ReadingClub c = clubsById.get(clubId);
        if (c == null) throw new BizException(ErrorCode.CLUB_NOT_FOUND);
        return c;
    }

    public int getTotalClubs() { return clubsById.size(); }
    public int getTotalPosts() { return postsById.size(); }

    private void unlockBadge(long userId, String code, String name) {
        badgesByUser.computeIfAbsent(userId, k -> new ConcurrentHashMap<>())
                .putIfAbsent(code, Map.of("badgeCode", code, "badgeName", name, "unlockedAt", System.currentTimeMillis()));
    }

    private DailyStat getOrCreateStat(long userId, LocalDate date) {
        return dailyStats.computeIfAbsent(userId + ":" + date, k -> new DailyStat(userId, date));
    }
}
