package com.joyread.common;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 统一 REST API 响应信封：{code, message, data, traceId, timestamp}
 */
public class ApiResponse<T> {
    private final int code;
    private final String message;
    private final T data;
    private final String traceId;
    private final long timestamp;

    public ApiResponse(int code, String message, T data, String traceId) {
        this.code = code;
        this.message = message;
        this.data = data;
        this.traceId = traceId == null ? UUID.randomUUID().toString().replace("-", "").substring(0, 12) : traceId;
        this.timestamp = System.currentTimeMillis();
    }

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(ErrorCode.OK.getCode(), ErrorCode.OK.getMessage(), data, null);
    }

    public static <T> ApiResponse<T> fail(ErrorCode err, String detail) {
        return new ApiResponse<>(err.getCode(), detail != null ? detail : err.getMessage(), null, null);
    }

    public int getCode() { return code; }
    public String getMessage() { return message; }
    public T getData() { return data; }
    public String getTraceId() { return traceId; }
    public long getTimestamp() { return timestamp; }

    public Map<String, Object> toMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("code", code);
        map.put("message", message);
        map.put("data", data);
        map.put("traceId", traceId);
        map.put("timestamp", timestamp);
        return map;
    }
}
