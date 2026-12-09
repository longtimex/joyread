package com.joyread.store;

import java.util.List;

/**
 * 闪卡复习流水仓储（对应 review_log 表）。
 */
public interface ReviewLogRepository {
    void append(ReviewLog log);

    List<ReviewLog> listByUser(long userId);
}
