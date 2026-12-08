package com.joyread.module.ai;

import com.joyread.common.BizException;
import com.joyread.common.ErrorCode;

import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * AI 配额原子控制与滑动窗口限流器（对齐 SDS 5.3 Redis Lua 原子配额与故障回滚语义）
 * - 单分钟滑窗限流：默认 <= 5 次
 * - 每日配额上限：默认 <= 30 次（可按用户动态配置）
 */
public class AiQuotaLuaGuard {
    private static final int DEFAULT_RATE_PER_MINUTE = 5;
    private static final long WINDOW_MS = 60_000L;

    private final int maxPerMinute;
    private final Map<String, Integer> dailyUsage = new ConcurrentHashMap<>();
    private final Map<Long, Deque<Long>> minuteWindows = new ConcurrentHashMap<>();

    public AiQuotaLuaGuard() {
        this(DEFAULT_RATE_PER_MINUTE);
    }

    public AiQuotaLuaGuard(int maxPerMinute) {
        this.maxPerMinute = maxPerMinute;
    }

    public synchronized int tryAcquireQuota(long userId, int userDailyQuota) {
        long now = System.currentTimeMillis();
        Deque<Long> q = minuteWindows.computeIfAbsent(userId, k -> new ArrayDeque<>());
        while (!q.isEmpty() && now - q.peekFirst() >= WINDOW_MS) {
            q.pollFirst();
        }
        if (q.size() >= maxPerMinute) {
            throw new BizException(ErrorCode.AI_QUOTA_EXCEEDED, "请求过于频繁，请 1 分钟后再试");
        }
        String dayKey = dayKey(userId);
        int used = dailyUsage.getOrDefault(dayKey, 0);
        if (used >= userDailyQuota) {
            throw new BizException(ErrorCode.AI_QUOTA_EXCEEDED, "今日 AI 伴读配额已耗尽，次日 00:00 自动重置");
        }
        q.addLast(now);
        dailyUsage.put(dayKey, used + 1);
        return userDailyQuota - (used + 1);
    }

    /** 外部大模型超时/异常时原子退还本次预扣配额（BR-22 / 顺序图 3） */
    public synchronized void rollbackQuota(long userId) {
        String dayKey = dayKey(userId);
        int used = dailyUsage.getOrDefault(dayKey, 0);
        if (used > 0) {
            dailyUsage.put(dayKey, used - 1);
        }
        Deque<Long> q = minuteWindows.get(userId);
        if (q != null && !q.isEmpty()) {
            q.pollLast();
        }
    }

    public int getRemaining(long userId, int userDailyQuota) {
        int used = dailyUsage.getOrDefault(dayKey(userId), 0);
        return Math.max(0, userDailyQuota - used);
    }

    private String dayKey(long userId) {
        return userId + ":" + LocalDate.now();
    }
}
