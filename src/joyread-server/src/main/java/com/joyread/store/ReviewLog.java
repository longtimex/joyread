package com.joyread.store;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 闪卡复习流水（对应 review_log 表）。
 */
public final class ReviewLog {
    private final String cardUuid;
    private final long userId;
    private final int rating;
    private final int prevInterval;
    private final int newInterval;
    private final int durationMs;
    private final long reviewedAt;

    public ReviewLog(String cardUuid, long userId, int rating, int prevInterval,
                     int newInterval, int durationMs, long reviewedAt) {
        this.cardUuid = cardUuid;
        this.userId = userId;
        this.rating = rating;
        this.prevInterval = prevInterval;
        this.newInterval = newInterval;
        this.durationMs = durationMs;
        this.reviewedAt = reviewedAt;
    }

    public String getCardUuid() { return cardUuid; }
    public long getUserId() { return userId; }
    public int getRating() { return rating; }
    public int getPrevInterval() { return prevInterval; }
    public int getNewInterval() { return newInterval; }
    public int getDurationMs() { return durationMs; }
    public long getReviewedAt() { return reviewedAt; }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("cardUuid", cardUuid);
        m.put("userId", userId);
        m.put("rating", rating);
        m.put("prevInterval", prevInterval);
        m.put("newInterval", newInterval);
        m.put("durationMs", durationMs);
        m.put("reviewedAt", reviewedAt);
        return m;
    }
}
