package com.joyread.store.jdbc;

/**
 * 唯一约束冲突（用于把「重复邮箱 / 重复 UUID」转成业务语义，而不是抛出底层 SQL 异常）。
 */
public class DuplicateKeyException extends RuntimeException {
    public DuplicateKeyException(String message, Throwable cause) {
        super(message, cause);
    }
}
