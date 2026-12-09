package com.joyread.module.review;

import com.joyread.common.BizException;
import com.joyread.common.DomainEventBus;
import com.joyread.common.ErrorCode;
import com.joyread.store.DailyNewCounterRepository;
import com.joyread.store.Repositories;
import com.joyread.store.ReviewCardRepository;
import com.joyread.store.ReviewLog;
import com.joyread.store.ReviewLogRepository;

import java.time.LocalDate;
import java.util.*;

/**
 * 闪卡创建、每日待复习队列调度与记忆保持率统计服务（FR-04-2 / FR-04-3）
 *
 * <p>持久化改造后：闪卡与复习流水落 {@link ReviewCardRepository} / {@link ReviewLogRepository}，
 * 每日新卡额度计数走 {@link DailyNewCounterRepository}（生产 Redis，TTL 1 天）。</p>
 */
public class ReviewService {
    private static final int DEFAULT_DAILY_NEW_LIMIT = 20;

    private final Sm2Scheduler scheduler = new Sm2Scheduler();
    private final DomainEventBus eventBus;
    private final ReviewCardRepository cards;
    private final ReviewLogRepository logs;
    private final DailyNewCounterRepository dailyNew;

    public ReviewService(Repositories repo, DomainEventBus eventBus) {
        this.eventBus = eventBus;
        this.cards = repo.reviewCards;
        this.logs = repo.reviewLogs;
        this.dailyNew = repo.dailyNewCards;
    }

    public ReviewCard createCard(long userId, long bookId, String annotationUuid, String cardTypeStr,
                                 String front, String back) {
        if (front == null || front.isBlank() || back == null || back.isBlank()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "闪卡正面与背面内容均不能为空");
        }
        if (front.length() > 1000 || back.length() > 1000) {
            throw new BizException(ErrorCode.BAD_REQUEST, "单面内容不能超过 1000 字");
        }
        ReviewCard.CardType type = "CLOZE".equalsIgnoreCase(cardTypeStr) ? ReviewCard.CardType.CLOZE : ReviewCard.CardType.QA;
        String uuid = UUID.randomUUID().toString();
        ReviewCard card = new ReviewCard(uuid, userId, bookId, annotationUuid, type, front.trim(), back.trim(), LocalDate.now());
        cards.insert(card);
        return card;
    }

    /** 冷启动体验闪卡预置（UX-01） */
    public void seedColdStartCards(long userId) {
        createCard(userId, 1002L, null, "QA",
                "模块化单体架构如何避免演变为“大泥球”？",
                "通过清晰业务包边界隔离，严禁跨模块直接调用对方 Mapper，并经由领域事件总线解耦异步联动。");
        createCard(userId, 1002L, null, "CLOZE",
                "SM-2 算法通过动态更新 {{熟练度因子 EF}}（下限 1.30）来拉长或缩短下次复习间隔。",
                "熟练度因子 EF");
    }

    /** 拉取今日待复习队列：到期复习优先，新学每日累计上限 20 张（BR-17） */
    public List<Map<String, Object>> getTodayDueQueue(long userId, LocalDate today) {
        LocalDate d = today == null ? LocalDate.now() : today;
        int alreadyIntroduced = dailyNew.get(userId, d);
        int remainingNewAllowance = Math.max(0, DEFAULT_DAILY_NEW_LIMIT - alreadyIntroduced);
        List<ReviewCard> dueReview = new ArrayList<>();
        List<ReviewCard> newCards = new ArrayList<>();
        for (ReviewCard c : cards.listByUser(userId)) {
            if (!c.isDue(d)) continue;
            if (c.getStatus() == ReviewCard.CardStatus.NEW) newCards.add(c);
            else dueReview.add(c);
        }
        List<Map<String, Object>> queue = new ArrayList<>();
        dueReview.forEach(c -> queue.add(c.toMap()));
        newCards.stream().limit(remainingNewAllowance).forEach(c -> queue.add(c.toMap()));
        return queue;
    }

    public ReviewCard submitReview(long userId, String cardUuid, int rating, int durationMs, LocalDate today) {
        ReviewCard card = cards.findByUuid(cardUuid).orElse(null);
        if (card == null || card.isDeleted()) {
            throw new BizException(ErrorCode.ENTITY_NOT_FOUND, "复习闪卡不存在");
        }
        if (card.getUserId() != userId) {
            throw new BizException(ErrorCode.FORBIDDEN, "禁止越权复习他人闪卡");
        }
        LocalDate reviewDate = today == null ? LocalDate.now() : today;
        boolean wasNew = card.getStatus() == ReviewCard.CardStatus.NEW;
        int prevInterval = card.getIntervalDays();
        scheduler.applyRating(card, rating, reviewDate);
        int newInterval = card.getIntervalDays();
        cards.update(card);
        if (wasNew) {
            dailyNew.increment(userId, reviewDate);
        }

        logs.append(new ReviewLog(cardUuid, userId, rating, prevInterval, newInterval,
                durationMs, System.currentTimeMillis()));

        eventBus.publish(new DomainEventBus.CardReviewedEvent(userId, cardUuid, rating, newInterval));
        return card;
    }

    public double getRetentionRate(long userId) {
        List<ReviewLog> userLogs = logs.listByUser(userId);
        if (userLogs.isEmpty()) return 100.0;
        long passed = userLogs.stream().filter(l -> l.getRating() >= 2).count();
        return Math.round((passed * 1000.0) / userLogs.size()) / 10.0;
    }

    public List<Map<String, Object>> listAllUserCards(long userId) {
        return cards.listByUser(userId).stream()
                .filter(c -> !c.isDeleted())
                .map(ReviewCard::toMap)
                .toList();
    }
}
