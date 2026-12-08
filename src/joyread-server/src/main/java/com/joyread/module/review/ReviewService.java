package com.joyread.module.review;

import com.joyread.common.BizException;
import com.joyread.common.DomainEventBus;
import com.joyread.common.ErrorCode;

import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 闪卡创建、每日待复习队列调度与记忆保持率统计服务（FR-04-2 / FR-04-3）
 */
public class ReviewService {
    private static final int DEFAULT_DAILY_NEW_LIMIT = 20;

    private final Sm2Scheduler scheduler = new Sm2Scheduler();
    private final DomainEventBus eventBus;
    private final Map<String, ReviewCard> cardsByUuid = new ConcurrentHashMap<>();
    private final List<Map<String, Object>> reviewLogs = Collections.synchronizedList(new ArrayList<>());
    private final Map<String, Integer> dailyNewIntroduced = new ConcurrentHashMap<>();

    public ReviewService(DomainEventBus eventBus) {
        this.eventBus = eventBus;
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
        cardsByUuid.put(uuid, card);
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
        int alreadyIntroduced = dailyNewIntroduced.getOrDefault(userId + ":" + d, 0);
        int remainingNewAllowance = Math.max(0, DEFAULT_DAILY_NEW_LIMIT - alreadyIntroduced);
        List<ReviewCard> dueReview = new ArrayList<>();
        List<ReviewCard> newCards = new ArrayList<>();
        for (ReviewCard c : cardsByUuid.values()) {
            if (c.getUserId() != userId || !c.isDue(d)) continue;
            if (c.getStatus() == ReviewCard.CardStatus.NEW) newCards.add(c);
            else dueReview.add(c);
        }
        List<Map<String, Object>> queue = new ArrayList<>();
        dueReview.forEach(c -> queue.add(c.toMap()));
        newCards.stream().limit(remainingNewAllowance).forEach(c -> queue.add(c.toMap()));
        return queue;
    }

    public ReviewCard submitReview(long userId, String cardUuid, int rating, int durationMs, LocalDate today) {
        ReviewCard card = cardsByUuid.get(cardUuid);
        if (card == null || card.isDeleted()) {
            throw new BizException(ErrorCode.ENTITY_NOT_FOUND, "复习闪卡不存在");
        }
        if (card.getUserId() != userId) {
            throw new BizException(ErrorCode.FORBIDDEN, "禁止越权复习他人闪卡");
        }
        LocalDate reviewDate = today == null ? LocalDate.now() : today;
        int prevInterval;
        int newInterval;
        synchronized (card) {
            boolean wasNew = card.getStatus() == ReviewCard.CardStatus.NEW;
            prevInterval = card.getIntervalDays();
            scheduler.applyRating(card, rating, reviewDate);
            newInterval = card.getIntervalDays();
            if (wasNew) {
                dailyNewIntroduced.merge(userId + ":" + reviewDate, 1, Integer::sum);
            }
        }

        Map<String, Object> log = new LinkedHashMap<>();
        log.put("cardUuid", cardUuid);
        log.put("userId", userId);
        log.put("rating", rating);
        log.put("prevInterval", prevInterval);
        log.put("newInterval", newInterval);
        log.put("durationMs", durationMs);
        log.put("reviewedAt", System.currentTimeMillis());
        reviewLogs.add(log);

        eventBus.publish(new DomainEventBus.CardReviewedEvent(userId, cardUuid, rating, newInterval));
        return card;
    }

    public double getRetentionRate(long userId) {
        List<Map<String, Object>> userLogs;
        synchronized (reviewLogs) {
            userLogs = reviewLogs.stream()
                    .filter(l -> ((Number) l.get("userId")).longValue() == userId)
                    .toList();
        }
        if (userLogs.isEmpty()) return 100.0;
        long passed = userLogs.stream().filter(l -> ((Number) l.get("rating")).intValue() >= 2).count();
        return Math.round((passed * 1000.0) / userLogs.size()) / 10.0;
    }

    public List<Map<String, Object>> listAllUserCards(long userId) {
        return cardsByUuid.values().stream()
                .filter(c -> c.getUserId() == userId && !c.isDeleted())
                .map(ReviewCard::toMap)
                .toList();
    }
}
