package com.joyread.module.review;

import com.joyread.common.BizException;
import com.joyread.common.ErrorCode;

import java.time.LocalDate;

/**
 * SM-2 间隔重复调度算法引擎（严格对齐 SDS 3.4 图 3.4.2-B 算法实现）
 */
public class Sm2Scheduler {
    private static final double MIN_EASE_FACTOR = 1.30;
    private static final int MASTERED_INTERVAL_DAYS = 90;

    /**
     * 执行一次 SM-2 调度更新
     * @param card 待复习卡片
     * @param rating 用户 4 档自评：1=忘记, 2=模糊, 3=记得, 4=熟练
     * @param today 当前日期
     */
    public void applyRating(ReviewCard card, int rating, LocalDate today) {
        if (rating < 1 || rating > 4) {
            throw new BizException(ErrorCode.BAD_REQUEST, "复习自评必须为 1~4 档");
        }
        int q = mapRatingToQuality(rating);

        if (q < 3) {
            // 回忆失败：重置连续成功次数，降级重学
            card.setRepetitions(0);
            card.setIntervalDays(1);
            card.setConsecutiveHighRatings(0);
            card.setStatus(card.getStatus() == ReviewCard.CardStatus.NEW
                    ? ReviewCard.CardStatus.LEARNING
                    : ReviewCard.CardStatus.RELEARNING);
            card.setNextReviewDate(today.plusDays(1));
        } else {
            int reps = card.getRepetitions() + 1;
            int nextInterval;
            if (reps == 1) {
                nextInterval = 1;
            } else if (reps == 2) {
                nextInterval = 6;
            } else {
                nextInterval = (int) Math.max(1, Math.round(card.getIntervalDays() * card.getEaseFactor()));
            }
            card.setRepetitions(reps);
            card.setIntervalDays(nextInterval);

            // 更新熟练度因子 EF' = max(1.3, EF + 0.1 - (5 - Q) * (0.08 + (5 - Q) * 0.02))
            int diff = 5 - q;
            double newEf = card.getEaseFactor() + (0.1 - diff * (0.08 + diff * 0.02));
            card.setEaseFactor(Math.max(MIN_EASE_FACTOR, Math.round(newEf * 100.0) / 100.0));

            if (q >= 4) {
                card.setConsecutiveHighRatings(card.getConsecutiveHighRatings() + 1);
            } else {
                card.setConsecutiveHighRatings(0);
            }

            if (nextInterval >= MASTERED_INTERVAL_DAYS && card.getConsecutiveHighRatings() >= 2) {
                card.setStatus(ReviewCard.CardStatus.MASTERED);
            } else {
                card.setStatus(ReviewCard.CardStatus.REVIEWING);
            }
            card.setNextReviewDate(today.plusDays(nextInterval));
        }
    }

    private int mapRatingToQuality(int rating) {
        return switch (rating) {
            case 1 -> 1; // 忘记
            case 2 -> 3; // 模糊
            case 3 -> 4; // 记得
            case 4 -> 5; // 熟练
            default -> 1;
        };
    }
}
