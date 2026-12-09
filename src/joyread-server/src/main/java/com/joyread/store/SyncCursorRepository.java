package com.joyread.store;

import java.util.List;
import java.util.Map;

/**
 * 用户级同步游标与增量变更日志（对应 sys_user.sync_seq + sync_change_log）。
 *
 * <p>一次 push 的推荐用法（事务内）：</p>
 * <pre>
 *   long seq = cursor.lockAndRead(userId);   // JDBC: SELECT sync_seq ... FOR UPDATE
 *   // 每条变更 seq++ 并写业务表 + recordChange(...)
 *   cursor.update(userId, seq);              // UPDATE sys_user SET sync_seq = ?
 * </pre>
 */
public interface SyncCursorRepository {

    /** 事务内读取并锁住用户游标行（内存实现等价于 current）。 */
    long lockAndRead(long userId);

    void update(long userId, long seq);

    /** 记录一条增量变更，供断点续传审计与调试。 */
    void recordChange(long userId, long syncVersion, String entityType, String entityKey);

    List<Map<String, Object>> listChanges(long userId);

    int countChanges(long userId);

    /** 单条变更的快捷自增（自带事务），返回新版本号。 */
    long next(long userId);

    long current(long userId);
}
