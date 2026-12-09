package com.joyread.store;

import com.joyread.module.review.ReviewCard;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * SM-2 闪卡仓储（对应 review_card 表）。
 */
public interface ReviewCardRepository {
    Optional<ReviewCard> findByUuid(String uuid);

    void insert(ReviewCard card);

    void update(ReviewCard card);

    List<ReviewCard> listByUser(long userId);

    /** 到期队列：next_review_date <= today（含新卡）。 */
    List<ReviewCard> listDue(long userId, LocalDate today);
}
