package com.joyread.store;

import java.util.List;
import java.util.Map;

/**
 * 后台操作审计日志仓储（对应 admin_audit_log 表）。
 */
public interface AuditLogRepository {
    void append(Map<String, Object> log);

    List<Map<String, Object>> listAll();

    int count();
}
