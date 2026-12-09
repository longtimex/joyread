package com.joyread.store;

import java.time.LocalDate;

/**
 * 每日新卡引入计数（Redis 型：{@code jr:review:new:{uid}:{date}}，TTL 1 天）。
 */
public interface DailyNewCounterRepository {
    int get(long userId, LocalDate date);

    int increment(long userId, LocalDate date);
}
