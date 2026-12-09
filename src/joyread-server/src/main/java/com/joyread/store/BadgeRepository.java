package com.joyread.store;

import java.util.List;
import java.util.Map;

/**
 * 用户成就徽章仓储（对应 user_badge 表，(user_id, badge_code) 唯一）。
 */
public interface BadgeRepository {
    List<Map<String, Object>> listByUser(long userId);

    /** @return 首次解锁返回 true，已存在返回 false */
    boolean insertIfAbsent(long userId, String code, String name, String description, long unlockedAt);
}
