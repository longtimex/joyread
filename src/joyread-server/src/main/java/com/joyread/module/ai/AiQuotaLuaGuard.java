package com.joyread.module.ai;

import com.joyread.store.QuotaStore;

/**
 * AI 配额原子控制与滑动窗口限流器（对齐 SDS 5.3 Redis Lua 原子配额与故障回滚语义）。
 *
 * <p>P1 起实际状态由 {@link QuotaStore} 承载：内存模式为同步窗口实现，
 * 生产模式由 Redis + Lua 脚本保证「清窗 → 限流 → 配额 → 扣减」单次原子执行。</p>
 */
public class AiQuotaLuaGuard {
    private static final int DEFAULT_RATE_PER_MINUTE = 5;

    public record QuotaLease(int remaining, String dayKey, long acquiredAt, String member) {}

    private final int maxPerMinute;
    private final QuotaStore store;

    public AiQuotaLuaGuard(QuotaStore store) {
        this(DEFAULT_RATE_PER_MINUTE, store);
    }

    public AiQuotaLuaGuard(int maxPerMinute, QuotaStore store) {
        this.maxPerMinute = maxPerMinute;
        this.store = store;
    }

    public int tryAcquireQuota(long userId, int userDailyQuota) {
        return tryAcquireLease(userId, userDailyQuota).remaining();
    }

    public QuotaLease tryAcquireLease(long userId, int userDailyQuota) {
        QuotaStore.QuotaLease lease = store.tryAcquire(userId, userDailyQuota, maxPerMinute);
        return new QuotaLease(lease.remaining(), lease.dayKey(), lease.acquiredAt(), lease.member());
    }

    /** 外部大模型超时/异常时原子退还本次预扣配额（BR-22 / 顺序图 3）。 */
    public void rollbackQuota(long userId) {
        rollbackQuota(userId, null);
    }

    public void rollbackQuota(long userId, QuotaLease lease) {
        QuotaStore.QuotaLease target = lease == null
                ? null
                : new QuotaStore.QuotaLease(lease.remaining(), lease.dayKey(), lease.acquiredAt(), lease.member());
        store.rollback(userId, target);
    }

    public int getRemaining(long userId, int userDailyQuota) {
        return store.remaining(userId, userDailyQuota);
    }
}
