package com.joyread.module.admin;

import com.joyread.common.BizException;
import com.joyread.common.ErrorCode;
import com.joyread.module.ai.AiCompanionService;
import com.joyread.module.auth.AuthService;
import com.joyread.module.auth.User;
import com.joyread.module.book.Book;
import com.joyread.module.book.BookService;
import com.joyread.module.club.ClubAndStatsService;
import com.joyread.module.club.ClubPost;
import com.joyread.store.AuditLogRepository;
import com.joyread.store.Repositories;

import java.util.*;

/**
 * 后台运营治理、社区举报审核与系统运行监控服务（FR-08，严格校验 ADMIN 角色）
 */
public class AdminService {
    private final AuthService authService;
    private final BookService bookService;
    private final AiCompanionService aiService;
    private final ClubAndStatsService clubService;
    private final AuditLogRepository auditLogs;

    public AdminService(Repositories repo, AuthService authService, BookService bookService,
                        AiCompanionService aiService, ClubAndStatsService clubService) {
        this.authService = authService;
        this.bookService = bookService;
        this.aiService = aiService;
        this.clubService = clubService;
        this.auditLogs = repo.auditLogs;
    }

    public void requireAdmin(String role) {
        if (!"ADMIN".equalsIgnoreCase(role)) {
            throw new BizException(ErrorCode.FORBIDDEN, "仅系统管理员可访问后台管理接口");
        }
    }

    public Map<String, Object> getSystemOverview(String role) {
        requireAdmin(role);
        Collection<Book> allBooks = bookService.getAllBooks();
        long readyBooks = allBooks.stream().filter(b -> b.getParseStatus() == Book.ParseStatus.READY).count();
        long failedBooks = allBooks.stream().filter(b -> b.getParseStatus() == Book.ParseStatus.FAILED).count();
        double parseSuccessRate = allBooks.isEmpty() ? 100.0 : Math.round((readyBooks * 1000.0) / allBooks.size()) / 10.0;

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("totalUsers", authService.getAllUsers().size());
        res.put("totalBooks", allBooks.size());
        res.put("readyBooks", readyBooks);
        res.put("failedBooks", failedBooks);
        res.put("parseSuccessRate", parseSuccessRate);
        res.put("totalClubs", clubService.getTotalClubs());
        res.put("totalPosts", clubService.getTotalPosts());
        res.put("aiTotalSessions", aiService.getTotalSessions());
        res.put("aiTotalTokens", aiService.getTotalTokensUsed());
        res.put("auditLogCount", auditLogs.count());
        return res;
    }

    public ClubPost auditClubPost(long adminUserId, String role, long postId, boolean approve, String reason) {
        requireAdmin(role);
        ClubPost.AuditStatus target = approve ? ClubPost.AuditStatus.APPROVED : ClubPost.AuditStatus.REJECTED;
        ClubPost post = clubService.moderatePost(postId, target);
        Map<String, Object> log = new LinkedHashMap<>();
        log.put("adminUserId", adminUserId);
        log.put("action", approve ? "APPROVE_POST" : "REJECT_POST");
        log.put("targetPostId", postId);
        log.put("reason", reason == null ? "" : reason);
        log.put("createdAt", System.currentTimeMillis());
        auditLogs.append(log);
        return post;
    }

    public User updateUserStatusOrQuota(long adminUserId, String role, long targetUserId, Boolean active, Integer aiQuotaDaily) {
        requireAdmin(role);
        User u = authService.getUserOrThrow(targetUserId);
        if (active != null) {
            u.setActive(active);
            if (!active) {
                authService.revokeAllDevices(targetUserId);
            }
        }
        if (aiQuotaDaily != null && aiQuotaDaily >= 0) u.setAiQuotaDaily(aiQuotaDaily);
        authService.persistUser(u);
        auditLogs.append(Map.of("adminUserId", adminUserId, "action", "UPDATE_USER",
                "targetUserId", targetUserId, "createdAt", System.currentTimeMillis()));
        return u;
    }

    public List<Map<String, Object>> getAuditLogs(String role) {
        requireAdmin(role);
        return auditLogs.listAll();
    }
}
