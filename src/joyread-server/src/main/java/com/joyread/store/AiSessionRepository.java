package com.joyread.store;

import java.util.List;
import java.util.Map;

/**
 * AI 伴读会话仓储（对应 ai_session 表）。
 */
public interface AiSessionRepository {
    void append(Map<String, Object> session);

    List<Map<String, Object>> listAll();

    int count();

    long totalTokens();
}
