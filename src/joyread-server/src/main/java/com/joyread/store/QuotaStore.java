package com.joyread.store;

import com.joyread.common.BizException;
import com.joyread.common.ErrorCode;

/**
 * AI 配额原子控制（Redis + Lua：{@code jr:ai:day:{uid}:{date}} / {@code jr:ai:win:{uid}}）。
 * 单分钟滑动窗口限流 + 每日配额，超额时按既有错误码抛 {@link BizException}。
 */
public interface QuotaStore {

    /** @param member 分钟窗口 ZSET 成员，回滚时精确撤销本次占用 */
    record QuotaLease(int remaining, String dayKey, long acquiredAt, String member) {}

    QuotaLease tryAcquire(long userId, int dailyQuota, int maxPerMinute) throws BizException;

    void rollback(long userId, QuotaLease lease);

    int remaining(long userId, int dailyQuota);

    /** 默认错误码保持与既有 API 契约一致。 */
    default BizException rateLimited() {
        return new BizException(ErrorCode.AI_QUOTA_EXCEEDED, "请求过于频繁，请 1 分钟后再试");
    }

    default BizException quotaExhausted() {
        return new BizException(ErrorCode.AI_QUOTA_EXCEEDED, "今日 AI 伴读配额已耗尽，次日 00:00 自动重置");
    }
}
