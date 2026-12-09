package com.joyread.store.jdbc;

import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * 行映射函数，避免各仓储重复 try/catch。
 */
@FunctionalInterface
public interface RowMapper<T> {
    T map(ResultSet rs) throws SQLException;
}
