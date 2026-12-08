package com.joyread.module.review;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * SM-2 间隔重复复习闪卡实体（对应 review_card 表及状态图 2-A）
 */
public class ReviewCard {
    public enum CardType { QA, CLOZE }
    public enum CardStatus { NEW, LEARNING, REVIEWING, RELEARNING, MASTERED, ARCHIVED }

    private final String uuid;
    private final long userId;
    private final long bookId;
    private final String annotationUuid;
    private final CardType cardType;
    private String frontContent;
    private String backContent;
    private double easeFactor = 2.50;
    private int intervalDays = 0;
    private int repetitions = 0;
    private LocalDate nextReviewDate;
    private CardStatus status = CardStatus.NEW;
    private int consecutiveHighRatings = 0;
    private boolean deleted;

    public ReviewCard(String uuid, long userId, long bookId, String annotationUuid,
                      CardType cardType, String frontContent, String backContent, LocalDate initialDate) {
        this.uuid = uuid;
        this.userId = userId;
        this.bookId = bookId;
        this.annotationUuid = annotationUuid;
        this.cardType = cardType == null ? CardType.QA : cardType;
        this.frontContent = frontContent;
        this.backContent = backContent;
        this.nextReviewDate = initialDate == null ? LocalDate.now() : initialDate;
    }

    public boolean isDue(LocalDate today) {
        return !deleted && status != CardStatus.ARCHIVED && !nextReviewDate.isAfter(today);
    }

    public String getUuid() { return uuid; }
    public long getUserId() { return userId; }
    public long getBookId() { return bookId; }
    public String getAnnotationUuid() { return annotationUuid; }
    public CardType getCardType() { return cardType; }
    public String getFrontContent() { return frontContent; }
    public void setFrontContent(String frontContent) { this.frontContent = frontContent; }
    public String getBackContent() { return backContent; }
    public void setBackContent(String backContent) { this.backContent = backContent; }
    public double getEaseFactor() { return easeFactor; }
    public void setEaseFactor(double easeFactor) { this.easeFactor = easeFactor; }
    public int getIntervalDays() { return intervalDays; }
    public void setIntervalDays(int intervalDays) { this.intervalDays = intervalDays; }
    public int getRepetitions() { return repetitions; }
    public void setRepetitions(int repetitions) { this.repetitions = repetitions; }
    public LocalDate getNextReviewDate() { return nextReviewDate; }
    public void setNextReviewDate(LocalDate nextReviewDate) { this.nextReviewDate = nextReviewDate; }
    public CardStatus getStatus() { return status; }
    public void setStatus(CardStatus status) { this.status = status; }
    public int getConsecutiveHighRatings() { return consecutiveHighRatings; }
    public void setConsecutiveHighRatings(int consecutiveHighRatings) { this.consecutiveHighRatings = consecutiveHighRatings; }
    public boolean isDeleted() { return deleted; }
    public void setDeleted(boolean deleted) { this.deleted = deleted; }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("uuid", uuid);
        m.put("bookId", bookId);
        m.put("annotationUuid", annotationUuid);
        m.put("cardType", cardType.name());
        m.put("frontContent", frontContent);
        m.put("backContent", backContent);
        m.put("easeFactor", Math.round(easeFactor * 100.0) / 100.0);
        m.put("intervalDays", intervalDays);
        m.put("repetitions", repetitions);
        m.put("nextReviewDate", nextReviewDate.toString());
        m.put("status", status.name());
        return m;
    }
}
