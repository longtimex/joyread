package com.joyread.store.jdbc;

import com.joyread.common.JsonUtil;
import com.joyread.store.AiSessionRepository;
import com.joyread.store.AuditLogRepository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 会话与后台审计日志的 MySQL 实现（对应 ai_session / admin_audit_log 表）。
 */
public final class JdbcMiscRepositories {

    private JdbcMiscRepositories() {
    }

    private static final String SESSION_COLUMNS =
            "id, user_id, book_id, chapter_index, scene_type, question, answer, prompt_tokens, completion_tokens";

    private static Map<String, Object> mapSession(ResultSet rs) throws SQLException {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("sessionId", rs.getLong("id"));
        m.put("userId", rs.getLong("user_id"));
        m.put("bookId", rs.getLong("book_id"));
        m.put("chapterIndex", rs.getInt("chapter_index"));
        m.put("sceneType", rs.getString("scene_type"));
        m.put("question", rs.getString("question"));
        m.put("answer", rs.getString("answer"));
        m.put("promptTokens", rs.getInt("prompt_tokens"));
        m.put("completionTokens", rs.getInt("completion_tokens"));
        return m;
    }

    public static AiSessionRepository aiSessions(Db db) {
        return new AiSessionRepository() {
            @Override
            public void append(Map<String, Object> session) {
                long id = session.get("sessionId") instanceof Number n ? n.longValue() : 0L;
                if (id > 0) {
                    db.update("INSERT INTO ai_session (" + SESSION_COLUMNS + ") VALUES (?,?,?,?,?,?,?,?,?)",
                            id,
                            JsonUtil.longVal(session, "userId", 0L),
                            JsonUtil.longVal(session, "bookId", 0L),
                            JsonUtil.intVal(session, "chapterIndex", 1),
                            JsonUtil.str(session, "sceneType", "QA"),
                            JsonUtil.str(session, "question", ""),
                            JsonUtil.str(session, "answer", ""),
                            JsonUtil.intVal(session, "promptTokens", 0),
                            JsonUtil.intVal(session, "completionTokens", 0));
                } else {
                    db.insert("INSERT INTO ai_session (user_id, book_id, chapter_index, scene_type, question, answer, "
                                    + "prompt_tokens, completion_tokens) VALUES (?,?,?,?,?,?,?,?)",
                            JsonUtil.longVal(session, "userId", 0L),
                            JsonUtil.longVal(session, "bookId", 0L),
                            JsonUtil.intVal(session, "chapterIndex", 1),
                            JsonUtil.str(session, "sceneType", "QA"),
                            JsonUtil.str(session, "question", ""),
                            JsonUtil.str(session, "answer", ""),
                            JsonUtil.intVal(session, "promptTokens", 0),
                            JsonUtil.intVal(session, "completionTokens", 0));
                }
            }

            @Override
            public List<Map<String, Object>> listAll() {
                return db.query("SELECT " + SESSION_COLUMNS + " FROM ai_session ORDER BY id",
                        JdbcMiscRepositories::mapSession);
            }

            @Override
            public int count() {
                return (int) db.queryLong("SELECT COUNT(*) FROM ai_session");
            }

            @Override
            public long totalTokens() {
                return db.queryLong("SELECT COALESCE(SUM(prompt_tokens + completion_tokens), 0) FROM ai_session");
            }
        };
    }

    public static AuditLogRepository auditLogs(Db db) {
        return new AuditLogRepository() {
            @Override
            public void append(Map<String, Object> log) {
                long operatorId = JsonUtil.longVal(log, "adminUserId", 0L);
                String action = JsonUtil.str(log, "action", "UNKNOWN");
                long targetPostId = JsonUtil.longVal(log, "targetPostId", 0L);
                long targetUserId = JsonUtil.longVal(log, "targetUserId", 0L);
                String targetType = targetPostId > 0 ? "POST" : (targetUserId > 0 ? "USER" : "SYSTEM");
                long targetId = targetPostId > 0 ? targetPostId : targetUserId;
                long createdAt = JsonUtil.longVal(log, "createdAt", System.currentTimeMillis());

                Map<String, Object> detail = new LinkedHashMap<>(log);
                detail.remove("adminUserId");
                detail.remove("action");
                detail.remove("createdAt");
                db.update("INSERT INTO admin_audit_log (operator_id, action, target_type, target_id, detail_json, created_at) "
                                + "VALUES (?,?,?,?,?,?)",
                        operatorId, action, targetType, targetId, JsonUtil.stringify(detail), Db.ts(createdAt));
            }

            @Override
            public List<Map<String, Object>> listAll() {
                return db.query("SELECT operator_id, action, target_type, target_id, detail_json, created_at "
                                + "FROM admin_audit_log ORDER BY id",
                        rs -> {
                            Map<String, Object> m = new LinkedHashMap<>();
                            m.put("adminUserId", rs.getLong("operator_id"));
                            m.put("action", rs.getString("action"));
                            m.put("createdAt", Db.millis(rs.getTimestamp("created_at")));
                            String detailJson = rs.getString("detail_json");
                            if (detailJson != null && !detailJson.isBlank()) {
                                m.putAll(JsonUtil.parseObject(detailJson));
                            }
                            String targetType = rs.getString("target_type");
                            long targetId = rs.getLong("target_id");
                            if ("POST".equals(targetType)) {
                                m.put("targetPostId", targetId);
                            } else if ("USER".equals(targetType)) {
                                m.put("targetUserId", targetId);
                            }
                            return m;
                        });
            }

            @Override
            public int count() {
                return (int) db.queryLong("SELECT COUNT(*) FROM admin_audit_log");
            }
        };
    }

    /** 供扩展：把详情列还原成可读字段（保留在仓储层便于审计导出复用）。 */
    static Map<String, Object> detailOf(String json) {
        return json == null || json.isBlank() ? new LinkedHashMap<>() : JsonUtil.parseObject(json);
    }

    static List<String> emptyList() {
        return new ArrayList<>();
    }
}
