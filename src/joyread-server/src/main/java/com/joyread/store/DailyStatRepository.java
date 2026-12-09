package com.joyread.store;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * 每日阅读统计仓储（对应 reading_stat_daily 表，(user_id, stat_date) 唯一）。
 */
public interface DailyStatRepository {
    Optional<DailyStat> find(long userId, LocalDate date);

    /** 存在则累加更新，不存在则插入。 */
    void save(DailyStat stat);

    List<DailyStat> listByUser(long userId);
}
