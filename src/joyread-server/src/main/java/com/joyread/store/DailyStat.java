package com.joyread.store;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 每日阅读统计（对应 reading_stat_daily 表）。
 */
public final class DailyStat {
    private final long userId;
    private final LocalDate date;
    private int durationSeconds;
    private int cardsReviewed;
    private boolean goalAchieved;
    private boolean usedStreakFreeze;
    private int pomodoroCount;

    public DailyStat(long userId, LocalDate date) {
        this.userId = userId;
        this.date = date;
    }

    public DailyStat(long userId, LocalDate date, int durationSeconds, int cardsReviewed,
                     boolean goalAchieved, boolean usedStreakFreeze, int pomodoroCount) {
        this(userId, date);
        this.durationSeconds = durationSeconds;
        this.cardsReviewed = cardsReviewed;
        this.goalAchieved = goalAchieved;
        this.usedStreakFreeze = usedStreakFreeze;
        this.pomodoroCount = pomodoroCount;
    }

    public long getUserId() { return userId; }
    public LocalDate getDate() { return date; }
    public int getDurationSeconds() { return durationSeconds; }
    public void setDurationSeconds(int durationSeconds) { this.durationSeconds = durationSeconds; }
    public void addDuration(int deltaSeconds) { this.durationSeconds += deltaSeconds; }
    public int getCardsReviewed() { return cardsReviewed; }
    public void setCardsReviewed(int cardsReviewed) { this.cardsReviewed = cardsReviewed; }
    public void incrementCardsReviewed() { this.cardsReviewed++; }
    public boolean isGoalAchieved() { return goalAchieved; }
    public void setGoalAchieved(boolean goalAchieved) { this.goalAchieved = goalAchieved; }
    public boolean isUsedStreakFreeze() { return usedStreakFreeze; }
    public void setUsedStreakFreeze(boolean usedStreakFreeze) { this.usedStreakFreeze = usedStreakFreeze; }
    public int getPomodoroCount() { return pomodoroCount; }
    public void setPomodoroCount(int pomodoroCount) { this.pomodoroCount = pomodoroCount; }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("date", date.toString());
        m.put("durationSeconds", durationSeconds);
        m.put("cardsReviewed", cardsReviewed);
        m.put("goalAchieved", goalAchieved);
        m.put("usedStreakFreeze", usedStreakFreeze);
        m.put("pomodoroCount", pomodoroCount);
        return m;
    }
}
