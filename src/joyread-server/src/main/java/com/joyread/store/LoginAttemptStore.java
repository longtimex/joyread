package com.joyread.store;

/**
 * 登录失败计数与锁定（Redis 型：{@code jr:login:fail:{email}}，TTL 15 分钟）。
 */
public interface LoginAttemptStore {
    /** 递增失败计数并刷新窗口 TTL，返回窗口内累计次数。 */
    int incrementFailure(String emailLower);

    long lockedUntil(String emailLower);

    void lock(String emailLower, long untilMillis);

    void reset(String emailLower);
}
