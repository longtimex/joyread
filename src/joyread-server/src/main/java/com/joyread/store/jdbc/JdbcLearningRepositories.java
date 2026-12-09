package com.joyread.store.jdbc;

import com.joyread.module.club.ClubPost;
import com.joyread.module.club.ReadingClub;
import com.joyread.module.review.ReviewCard;
import com.joyread.store.BadgeRepository;
import com.joyread.store.ClubPostRepository;
import com.joyread.store.ClubRepository;
import com.joyread.store.DailyStat;
import com.joyread.store.DailyStatRepository;
import com.joyread.store.ReviewCardRepository;
import com.joyread.store.ReviewLog;
import com.joyread.store.ReviewLogRepository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 复习 / 共读 / 统计 / 徽章仓储的 MySQL 实现
 * （review_card / review_log / reading_club / club_member / club_post / reading_stat_daily / user_badge）。
 */
public final class JdbcLearningRepositories {

    private JdbcLearningRepositories() {
    }

    // ------------------------------------------------------------------ 复习闪卡

    private static final String CARD_COLUMNS =
            "uuid, user_id, book_id, annotation_uuid, card_type, front_content, back_content, ease_factor, "
                    + "interval_days, repetitions, next_review_date, status, is_deleted, consecutive_high_ratings";

    private static ReviewCard mapCard(ResultSet rs) throws SQLException {
        ReviewCard c = new ReviewCard(rs.getString("uuid"), rs.getLong("user_id"), rs.getLong("book_id"),
                rs.getString("annotation_uuid"), ReviewCard.CardType.valueOf(rs.getString("card_type")),
                rs.getString("front_content"), rs.getString("back_content"),
                rs.getDate("next_review_date").toLocalDate());
        c.setEaseFactor(rs.getDouble("ease_factor"));
        c.setIntervalDays(rs.getInt("interval_days"));
        c.setRepetitions(rs.getInt("repetitions"));
        c.setStatus(ReviewCard.CardStatus.valueOf(rs.getString("status")));
        c.setDeleted(rs.getInt("is_deleted") == 1);
        c.setConsecutiveHighRatings(rs.getInt("consecutive_high_ratings"));
        return c;
    }

    public static ReviewCardRepository reviewCards(Db db) {
        return new ReviewCardRepository() {
            @Override
            public Optional<ReviewCard> findByUuid(String uuid) {
                return db.queryOne("SELECT " + CARD_COLUMNS + " FROM review_card WHERE uuid = ?",
                        JdbcLearningRepositories::mapCard, uuid);
            }

            @Override
            public void insert(ReviewCard c) {
                db.update("INSERT INTO review_card (" + CARD_COLUMNS + ") VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                        c.getUuid(), c.getUserId(), c.getBookId(), c.getAnnotationUuid(),
                        c.getCardType().name(), c.getFrontContent(), c.getBackContent(), c.getEaseFactor(),
                        c.getIntervalDays(), c.getRepetitions(), c.getNextReviewDate(), c.getStatus().name(),
                        c.isDeleted() ? 1 : 0, c.getConsecutiveHighRatings());
            }

            @Override
            public void update(ReviewCard c) {
                int rows = db.update("UPDATE review_card SET front_content = ?, back_content = ?, ease_factor = ?, "
                                + "interval_days = ?, repetitions = ?, next_review_date = ?, status = ?, is_deleted = ?, "
                                + "consecutive_high_ratings = ? WHERE uuid = ?",
                        c.getFrontContent(), c.getBackContent(), c.getEaseFactor(), c.getIntervalDays(),
                        c.getRepetitions(), c.getNextReviewDate(), c.getStatus().name(), c.isDeleted() ? 1 : 0,
                        c.getConsecutiveHighRatings(), c.getUuid());
                if (rows == 0) {
                    insert(c);
                }
            }

            @Override
            public List<ReviewCard> listByUser(long userId) {
                return db.query("SELECT " + CARD_COLUMNS + " FROM review_card WHERE user_id = ? ORDER BY id",
                        JdbcLearningRepositories::mapCard, userId);
            }

            @Override
            public List<ReviewCard> listDue(long userId, LocalDate today) {
                return db.query("SELECT " + CARD_COLUMNS + " FROM review_card WHERE user_id = ? AND is_deleted = 0 "
                                + "AND status <> 'ARCHIVED' AND next_review_date <= ? ORDER BY next_review_date, id",
                        JdbcLearningRepositories::mapCard, userId, today);
            }
        };
    }

    public static ReviewLogRepository reviewLogs(Db db) {
        return new ReviewLogRepository() {
            @Override
            public void append(ReviewLog log) {
                db.update("INSERT INTO review_log (card_uuid, user_id, rating, prev_interval, new_interval, "
                                + "duration_ms, reviewed_at) VALUES (?,?,?,?,?,?,?)",
                        log.getCardUuid(), log.getUserId(), log.getRating(), log.getPrevInterval(),
                        log.getNewInterval(), log.getDurationMs(), Db.ts(log.getReviewedAt()));
            }

            @Override
            public List<ReviewLog> listByUser(long userId) {
                return db.query("SELECT card_uuid, user_id, rating, prev_interval, new_interval, duration_ms, reviewed_at "
                                + "FROM review_log WHERE user_id = ? ORDER BY id",
                        rs -> new ReviewLog(rs.getString("card_uuid"), rs.getLong("user_id"), rs.getInt("rating"),
                                rs.getInt("prev_interval"), rs.getInt("new_interval"), rs.getInt("duration_ms"),
                                Db.millis(rs.getTimestamp("reviewed_at"))),
                        userId);
            }
        };
    }

    // ------------------------------------------------------------------ 共读小组

    private static final String CLUB_COLUMNS =
            "id, name, description, host_user_id, book_id, invite_code, spoiler_guard_enabled";

    private static ReadingClub mapClub(ResultSet rs) throws SQLException {
        return new ReadingClub(rs.getLong("id"), rs.getString("name"), rs.getString("description"),
                rs.getLong("host_user_id"), rs.getLong("book_id"), rs.getString("invite_code"),
                rs.getInt("spoiler_guard_enabled") == 1);
    }

    public static ClubRepository clubs(Db db) {
        return new ClubRepository() {
            private ReadingClub hydrate(ReadingClub club) {
                for (Long memberId : db.query("SELECT user_id FROM club_member WHERE club_id = ?",
                        rs -> rs.getLong(1), club.getId())) {
                    club.getMemberUserIds().add(memberId);
                }
                return club;
            }

            @Override
            public Optional<ReadingClub> findById(long clubId) {
                return db.queryOne("SELECT " + CLUB_COLUMNS + " FROM reading_club WHERE id = ?",
                        JdbcLearningRepositories::mapClub, clubId).map(this::hydrate);
            }

            @Override
            public Optional<ReadingClub> findByInviteCode(String inviteCode) {
                return db.queryOne("SELECT " + CLUB_COLUMNS + " FROM reading_club WHERE invite_code = ?",
                        JdbcLearningRepositories::mapClub, inviteCode).map(this::hydrate);
            }

            @Override
            public void insert(ReadingClub club) {
                db.inTx(() -> {
                    if (club.getId() <= 0) {
                        long id = db.insert("INSERT INTO reading_club (name, description, host_user_id, book_id, "
                                        + "invite_code, is_public, spoiler_guard_enabled, start_date, end_date, status) "
                                        + "VALUES (?,?,?,?,?,1,?,?,?, 'ACTIVE')",
                                club.getName(), club.getDescription(), club.getHostUserId(), club.getBookId(),
                                club.getInviteCode(), club.isSpoilerGuardEnabled() ? 1 : 0,
                                LocalDate.now(), LocalDate.now().plusDays(30));
                        club.assignId(id);
                    } else {
                        db.update("INSERT INTO reading_club (id, name, description, host_user_id, book_id, invite_code, "
                                        + "is_public, spoiler_guard_enabled, start_date, end_date, status) "
                                        + "VALUES (?,?,?,?,?,?,1,?,?,?, 'ACTIVE')",
                                club.getId(), club.getName(), club.getDescription(), club.getHostUserId(),
                                club.getBookId(), club.getInviteCode(), club.isSpoilerGuardEnabled() ? 1 : 0,
                                LocalDate.now(), LocalDate.now().plusDays(30));
                    }
                    for (Long memberId : club.getMemberUserIds()) {
                        addMember(club.getId(), memberId);
                    }
                    return null;
                });
            }

            @Override
            public void update(ReadingClub club) {
                db.update("UPDATE reading_club SET name = ?, description = ?, spoiler_guard_enabled = ? WHERE id = ?",
                        club.getName(), club.getDescription(), club.isSpoilerGuardEnabled() ? 1 : 0, club.getId());
            }

            @Override
            public List<ReadingClub> findAll() {
                List<ReadingClub> list = db.query("SELECT " + CLUB_COLUMNS + " FROM reading_club ORDER BY id",
                        JdbcLearningRepositories::mapClub);
                list.forEach(this::hydrate);
                return list;
            }

            @Override
            public boolean isMember(long clubId, long userId) {
                return db.exists("SELECT 1 FROM club_member WHERE club_id = ? AND user_id = ?", clubId, userId);
            }

            @Override
            public void addMember(long clubId, long userId) {
                try {
                    db.update("INSERT INTO club_member (club_id, user_id, role) VALUES (?,?,?)",
                            clubId, userId, "MEMBER");
                } catch (DuplicateKeyException ignored) {
                    // uk_member 保证幂等
                }
            }

            @Override
            public int countMembers(long clubId) {
                return (int) db.queryLong("SELECT COUNT(*) FROM club_member WHERE club_id = ?", clubId);
            }

            @Override
            public int count() {
                return (int) db.queryLong("SELECT COUNT(*) FROM reading_club");
            }

            @Override
            public boolean tryAddMember(long clubId, long userId, int maxMembers) {
                return db.inTx(() -> {
                    // 先锁小组行，再计数：多实例并发入组不会突破 100 人上限
                    db.queryLong("SELECT id FROM reading_club WHERE id = ? FOR UPDATE", clubId);
                    if (db.exists("SELECT 1 FROM club_member WHERE club_id = ? AND user_id = ?", clubId, userId)) {
                        return true;
                    }
                    if (db.queryLong("SELECT COUNT(*) FROM club_member WHERE club_id = ?", clubId) >= maxMembers) {
                        return false;
                    }
                    addMember(clubId, userId);
                    return true;
                });
            }
        };
    }

    // ------------------------------------------------------------------ 共读帖子

    private static final String POST_COLUMNS =
            "id, club_id, user_id, author_nickname, unlock_chapter_index, unlock_progress, quote_text, content, "
                    + "like_count, is_pinned, audit_status, created_at";

    private static ClubPost mapPost(ResultSet rs) throws SQLException {
        ClubPost p = new ClubPost(rs.getLong("id"), rs.getLong("club_id"), rs.getLong("user_id"),
                rs.getString("author_nickname"), rs.getInt("unlock_chapter_index"), rs.getDouble("unlock_progress"),
                rs.getString("quote_text"), rs.getString("content"),
                Db.millis(rs.getTimestamp("created_at")));
        p.setLikeCount(rs.getInt("like_count"));
        p.setPinned(rs.getInt("is_pinned") == 1);
        p.setAuditStatus(ClubPost.AuditStatus.valueOf(rs.getString("audit_status")));
        return p;
    }

    public static ClubPostRepository clubPosts(Db db) {
        return new ClubPostRepository() {
            @Override
            public void insert(ClubPost post) {
                db.update("INSERT INTO club_post (id, club_id, user_id, annotation_uuid, author_nickname, "
                                + "unlock_chapter_index, unlock_progress, quote_text, content, like_count, is_pinned, "
                                + "audit_status, created_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)",
                        post.getId(), post.getClubId(), post.getUserId(), null, post.getAuthorNickname(),
                        post.getUnlockChapterIndex(),
                        post.getUnlockProgress(), post.getQuoteText(), post.getContent(), post.getLikeCount(),
                        post.isPinned() ? 1 : 0, post.getAuditStatus().name(), Db.ts(post.getCreatedAt()));
            }

            @Override
            public Optional<ClubPost> findById(long postId) {
                return db.queryOne("SELECT " + POST_COLUMNS + " FROM club_post WHERE id = ?",
                        JdbcLearningRepositories::mapPost, postId);
            }

            @Override
            public List<ClubPost> listByClub(long clubId) {
                return db.query("SELECT " + POST_COLUMNS + " FROM club_post WHERE club_id = ? "
                                + "ORDER BY is_pinned DESC, created_at, id",
                        JdbcLearningRepositories::mapPost, clubId);
            }

            @Override
            public void update(ClubPost post) {
                db.update("UPDATE club_post SET like_count = ?, is_pinned = ?, audit_status = ? WHERE id = ?",
                        post.getLikeCount(), post.isPinned() ? 1 : 0, post.getAuditStatus().name(), post.getId());
            }

            @Override
            public int count() {
                return (int) db.queryLong("SELECT COUNT(*) FROM club_post");
            }
        };
    }

    // ------------------------------------------------------------------ 每日统计 / 徽章 / 番茄钟

    private static final String STAT_COLUMNS =
            "user_id, stat_date, duration_seconds, cards_reviewed, goal_achieved, used_streak_freeze, pomodoro_count";

    private static DailyStat mapStat(ResultSet rs) throws SQLException {
        return new DailyStat(rs.getLong("user_id"), rs.getDate("stat_date").toLocalDate(),
                rs.getInt("duration_seconds"), rs.getInt("cards_reviewed"),
                rs.getInt("goal_achieved") == 1, rs.getInt("used_streak_freeze") == 1,
                rs.getInt("pomodoro_count"));
    }

    public static DailyStatRepository dailyStats(Db db) {
        return new DailyStatRepository() {
            @Override
            public Optional<DailyStat> find(long userId, LocalDate date) {
                return db.queryOne("SELECT " + STAT_COLUMNS + " FROM reading_stat_daily WHERE user_id = ? AND stat_date = ?",
                        JdbcLearningRepositories::mapStat, userId, date);
            }

            @Override
            public void save(DailyStat stat) {
                int rows = db.update("UPDATE reading_stat_daily SET duration_seconds = ?, cards_reviewed = ?, "
                                + "goal_achieved = ?, used_streak_freeze = ?, pomodoro_count = ? "
                                + "WHERE user_id = ? AND stat_date = ?",
                        stat.getDurationSeconds(), stat.getCardsReviewed(), stat.isGoalAchieved() ? 1 : 0,
                        stat.isUsedStreakFreeze() ? 1 : 0, stat.getPomodoroCount(), stat.getUserId(), stat.getDate());
                if (rows == 0) {
                    db.update("INSERT INTO reading_stat_daily (" + STAT_COLUMNS + ") VALUES (?,?,?,?,?,?,?)",
                            stat.getUserId(), stat.getDate(), stat.getDurationSeconds(), stat.getCardsReviewed(),
                            stat.isGoalAchieved() ? 1 : 0, stat.isUsedStreakFreeze() ? 1 : 0, stat.getPomodoroCount());
                }
            }

            @Override
            public List<DailyStat> listByUser(long userId) {
                return db.query("SELECT " + STAT_COLUMNS + " FROM reading_stat_daily WHERE user_id = ? ORDER BY stat_date",
                        JdbcLearningRepositories::mapStat, userId);
            }
        };
    }

    public static BadgeRepository badges(Db db) {
        return new BadgeRepository() {
            @Override
            public List<Map<String, Object>> listByUser(long userId) {
                return db.query("SELECT badge_code, badge_name, description, unlocked_at FROM user_badge "
                                + "WHERE user_id = ? ORDER BY id",
                        rs -> {
                            Map<String, Object> m = new LinkedHashMap<>();
                            m.put("badgeCode", rs.getString("badge_code"));
                            m.put("badgeName", rs.getString("badge_name"));
                            m.put("description", rs.getString("description") == null ? "" : rs.getString("description"));
                            m.put("unlockedAt", Db.millis(rs.getTimestamp("unlocked_at")));
                            return m;
                        },
                        userId);
            }

            @Override
            public boolean insertIfAbsent(long userId, String code, String name, String description, long unlockedAt) {
                try {
                    db.update("INSERT INTO user_badge (user_id, badge_code, badge_name, description, unlocked_at) "
                                    + "VALUES (?,?,?,?,?)",
                            userId, code, name, description, Db.ts(unlockedAt));
                    return true;
                } catch (DuplicateKeyException e) {
                    return false;
                }
            }
        };
    }

    /** 供扩展：把共读成员集合转成 userId 列表。 */
    static List<Long> memberIds(ReadingClub club) {
        return new ArrayList<>(club.getMemberUserIds());
    }
}
