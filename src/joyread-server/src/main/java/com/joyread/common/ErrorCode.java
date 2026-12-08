package com.joyread.common;

/**
 * 悦读云统一业务错误码枚举（严格对齐 SDS 第 7.1 节错误码分段规范）
 */
public enum ErrorCode {
    OK(200, "ok"),
    BAD_REQUEST(40001, "参数校验失败"),
    INVALID_FILE_MAGIC(40002, "文件魔数与声明格式不符"),
    FILE_TOO_LARGE(40003, "单文件大小超过 100MB 上限"),
    CLIPPER_FAILED(40004, "网页抓取或正文抽取失败"),
    TOKEN_EXPIRED(40101, "访问令牌无效或已过期"),
    DEVICE_REVOKED(40102, "当前设备已被踢出下线"),
    ACCOUNT_LOCKED(40103, "连续输错密码5次，账号已锁定15分钟"),
    INVALID_CREDENTIALS(40104, "邮箱或密码错误"),
    FORBIDDEN(40301, "权限不足或越权访问"),
    ACCOUNT_BANNED(40302, "账号已被管理员封禁"),
    STORAGE_QUOTA_EXCEEDED(40304, "云端存储配额不足"),
    AI_QUOTA_EXCEEDED(40305, "今日 AI 伴读配额已耗尽或触发分钟限流"),
    SENSITIVE_CONTENT(40306, "内容包含违规敏感词，已被风控拦截"),
    BOOK_NOT_FOUND(40401, "目标电子书不存在或已清理"),
    CLUB_NOT_FOUND(40402, "共读小组或邀请码无效"),
    ENTITY_NOT_FOUND(40403, "请求资源不存在"),
    SYNC_CONFLICT(40901, "检测到多端并发修改冲突，已保留历史副本"),
    DUPLICATE_EMAIL(40902, "该邮箱已注册"),
    CLUB_FULL(40903, "共读小组已达 100 人上限"),
    INTERNAL_ERROR(50001, "服务内部异常"),
    AI_SERVICE_UNAVAILABLE(50301, "AI 伴读服务暂不可用，已自动退还本次额度");

    private final int code;
    private final String message;

    ErrorCode(int code, String message) {
        this.code = code;
        this.message = message;
    }

    public int getCode() {
        return code;
    }

    public String getMessage() {
        return message;
    }
}
