package com.joyread.store.jdbc;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * 轻量 JDBC 访问层：HikariCP 连接池 + 线程绑定事务（对齐《持久化改造方案》5.1 的 TxManager 设计）。
 *
 * <p>事务语义：{@link #inTx(Supplier)} 内部的所有仓储调用复用同一连接，正常返回提交、异常回滚；
 * 未处于事务时每个方法各自取用池化连接，用完即还。</p>
 */
public final class Db implements AutoCloseable {

    private final HikariDataSource dataSource;
    private final ThreadLocal<Connection> bound = new ThreadLocal<>();

    public Db(String jdbcUrl, String user, String password) {
        HikariConfig cfg = new HikariConfig();
        cfg.setJdbcUrl(jdbcUrl);
        cfg.setUsername(user);
        cfg.setPassword(password == null ? "" : password);
        cfg.setPoolName("joyread-pool");
        cfg.setMaximumPoolSize(12);
        cfg.setMinimumIdle(2);
        cfg.setConnectionTimeout(5_000);
        cfg.setValidationTimeout(2_000);
        cfg.setIdleTimeout(60_000);
        this.dataSource = new HikariDataSource(cfg);
    }

    /** 事务模板：同一线程内的仓储调用共享连接，异常整体回滚。 */
    public <T> T inTx(Supplier<T> work) {
        Connection existing = bound.get();
        if (existing != null) {
            return work.get();
        }
        try (Connection conn = dataSource.getConnection()) {
            boolean previousAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);
            bound.set(conn);
            try {
                T result = work.get();
                conn.commit();
                return result;
            } catch (RuntimeException | Error e) {
                conn.rollback();
                throw e;
            } finally {
                bound.remove();
                conn.setAutoCommit(previousAutoCommit);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("事务执行失败: " + e.getMessage(), e);
        }
    }

    public int update(String sql, Object... args) {
        Connection conn = acquire();
        boolean owned = bound.get() == null;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            bind(ps, args);
            return ps.executeUpdate();
        } catch (SQLException e) {
            if (isDuplicateKey(e)) {
                throw new DuplicateKeyException(e.getMessage(), e);
            }
            throw new IllegalStateException("SQL 执行失败: " + sql + " -> " + e.getMessage(), e);
        } finally {
            release(conn, owned);
        }
    }

    /** 插入并返回自增主键。 */
    public long insert(String sql, Object... args) {
        Connection conn = acquire();
        boolean owned = bound.get() == null;
        try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            bind(ps, args);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                return keys.next() ? keys.getLong(1) : 0L;
            }
        } catch (SQLException e) {
            if (isDuplicateKey(e)) {
                throw new DuplicateKeyException(e.getMessage(), e);
            }
            throw new IllegalStateException("SQL 执行失败: " + sql + " -> " + e.getMessage(), e);
        } finally {
            release(conn, owned);
        }
    }

    public <T> List<T> query(String sql, RowMapper<T> mapper, Object... args) {
        Connection conn = acquire();
        boolean owned = bound.get() == null;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            bind(ps, args);
            try (ResultSet rs = ps.executeQuery()) {
                List<T> rows = new ArrayList<>();
                while (rs.next()) {
                    rows.add(mapper.map(rs));
                }
                return rows;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("SQL 查询失败: " + sql + " -> " + e.getMessage(), e);
        } finally {
            release(conn, owned);
        }
    }

    public <T> Optional<T> queryOne(String sql, RowMapper<T> mapper, Object... args) {
        List<T> rows = query(sql, mapper, args);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    public long queryLong(String sql, Object... args) {
        return queryOne(sql, rs -> rs.getLong(1), args).orElse(0L);
    }

    public boolean exists(String sql, Object... args) {
        return queryOne(sql, rs -> Boolean.TRUE, args).orElse(false);
    }

    /** 借出一个池化连接（调用方负责关闭），供 Schema 初始化等测试场景使用。 */
    public Connection borrow() {
        try {
            return dataSource.getConnection();
        } catch (SQLException e) {
            throw new IllegalStateException("获取数据库连接失败: " + e.getMessage(), e);
        }
    }

    public static Timestamp ts(Long millis) {
        return millis == null ? null : new Timestamp(millis);
    }

    public static long millis(Timestamp ts) {
        return ts == null ? 0L : ts.getTime();
    }

    /** 主键/唯一键冲突识别：H2 为 23505，MySQL 为 23000 + Duplicate entry。 */
    public static boolean isDuplicateKey(SQLException e) {
        if (e instanceof SQLIntegrityConstraintViolationException) {
            return true;
        }
        String state = e.getSQLState();
        String msg = e.getMessage() == null ? "" : e.getMessage().toLowerCase();
        return "23505".equals(state) || ("23000".equals(state) && msg.contains("duplicate"));
    }

    private Connection acquire() {
        Connection boundConn = bound.get();
        if (boundConn != null) {
            return boundConn;
        }
        try {
            return dataSource.getConnection();
        } catch (SQLException e) {
            throw new IllegalStateException("获取数据库连接失败: " + e.getMessage(), e);
        }
    }

    private void release(Connection conn, boolean owned) {
        if (owned) {
            try {
                conn.close();
            } catch (SQLException ignored) {
            }
        }
    }

    private static void bind(PreparedStatement ps, Object... args) throws SQLException {
        for (int i = 0; i < args.length; i++) {
            Object v = args[i];
            if (v instanceof Timestamp t) {
                ps.setTimestamp(i + 1, t);
            } else if (v instanceof Boolean b) {
                ps.setInt(i + 1, b ? 1 : 0);
            } else {
                ps.setObject(i + 1, v);
            }
        }
    }

    @Override
    public void close() {
        dataSource.close();
    }
}
