package com.joyread.server;

import com.joyread.common.ApiResponse;
import com.joyread.common.BizException;
import com.joyread.common.ErrorCode;
import com.joyread.common.JsonUtil;
import com.joyread.module.ai.AiCompanionService;
import com.joyread.module.auth.JwtTokenProvider;
import com.joyread.module.auth.User;
import com.joyread.module.book.Book;
import com.joyread.module.book.BookChapter;
import com.joyread.module.book.UserBookshelf;
import com.joyread.module.club.ClubPost;
import com.joyread.module.club.ReadingClub;
import com.joyread.module.review.ReviewCard;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;

/**
 * 统一 REST + SSE 协议分发器（类似 Spring DispatcherServlet / MockMvc）：
 * - 生产模式由 JoyReadEmbeddedServer 绑定真实 HTTP 端口调用；
 * - 集成测试模式可直接调用 dispatch() 验证完整路径路由、Bearer JWT 鉴权、JSON/SSE 编解码与 HTTP 状态码。
 */
public class JoyReadApiDispatcher {
    public record HttpResult(int statusCode, String contentType, String body) {}

    private final JoyReadContext ctx;

    public JoyReadApiDispatcher(JoyReadContext ctx) {
        this.ctx = ctx;
    }

    public HttpResult dispatch(String method, String fullPath, Map<String, String> headers, String rawBody) {
        try {
            String m = method == null ? "GET" : method.toUpperCase(Locale.ROOT);
            String safeFullPath = (fullPath == null || fullPath.isBlank()) ? "/" : fullPath;
            String path = safeFullPath;
            String rawQuery = null;
            int qIdx = safeFullPath.indexOf('?');
            if (qIdx >= 0) {
                path = safeFullPath.substring(0, qIdx);
                rawQuery = safeFullPath.substring(qIdx + 1);
            }
            Map<String, String> query = parseQuery(rawQuery);
            Map<String, String> hdrs = headers == null ? Map.of() : headers;

            if ("GET".equals(m) && "/health".equals(path)) {
                return okJson(Map.of("status", "UP", "service", "joyread-server"));
            }

            // 公开鉴权端点
            if ("POST".equals(m) && "/api/v1/auth/register".equals(path)) {
                Map<String, Object> body = JsonUtil.parseObject(rawBody);
                return okJson(ctx.authService.register(
                        JsonUtil.str(body, "email", ""), JsonUtil.str(body, "password", ""),
                        JsonUtil.str(body, "nickname", ""), JsonUtil.str(body, "deviceId", ""),
                        JsonUtil.str(body, "platform", "WEB"), JsonUtil.str(body, "deviceName", "Web-Browser")
                ));
            }
            if ("POST".equals(m) && "/api/v1/auth/login".equals(path)) {
                Map<String, Object> body = JsonUtil.parseObject(rawBody);
                return okJson(ctx.authService.login(
                        JsonUtil.str(body, "email", ""), JsonUtil.str(body, "password", ""),
                        JsonUtil.str(body, "deviceId", ""), JsonUtil.str(body, "platform", "WEB"),
                        JsonUtil.str(body, "deviceName", "Web-Browser")
                ));
            }
            if ("POST".equals(m) && "/api/v1/auth/refresh".equals(path)) {
                Map<String, Object> body = JsonUtil.parseObject(rawBody);
                return okJson(ctx.authService.refresh(JsonUtil.str(body, "refreshToken", "")));
            }

            // 强制 Bearer JWT 鉴权（同时校验账号封禁状态与实时角色）
            JwtTokenProvider.TokenClaims claims = authenticate(hdrs);
            long uid = claims.userId();
            User authUser = ctx.authService.getUserOrThrow(uid);
            if (!authUser.isActive()) {
                throw new BizException(ErrorCode.ACCOUNT_BANNED);
            }
            String activeRole = authUser.getRole();

            // 用户设备、跨端阅读偏好与归档
            if ("GET".equals(m) && "/api/v1/user/preferences".equals(path)) {
                return okJson(ctx.authService.getStructuredPreferences(uid));
            }
            if ("PUT".equals(m) && "/api/v1/user/preferences".equals(path)) {
                return okJson(ctx.authService.updateStructuredPreferences(uid, JsonUtil.parseObject(rawBody)));
            }
            if ("GET".equals(m) && "/api/v1/user/devices".equals(path)) {
                return okJson(ctx.authService.listDevices(uid));
            }
            if ("DELETE".equals(m) && path.matches("^/api/v1/user/devices/\\d+$")) {
                long devRecId = parseLongParam(path.substring("/api/v1/user/devices/".length()), "deviceRecordId");
                ctx.authService.revokeDevice(uid, devRecId);
                return okJson(Map.of("revoked", true));
            }
            if ("POST".equals(m) && "/api/v1/user/export-archive".equals(path)) {
                String md = ctx.knowledgeGraphService.exportMarkdown(uid, null);
                Map<String, Object> snap = Map.of(
                        "bookshelf", ctx.bookService.listBookshelf(uid, false),
                        "cards", ctx.reviewService.listAllUserCards(uid),
                        "dashboard", ctx.clubAndStatsService.getDashboard(uid, LocalDate.now())
                );
                byte[] zip = ctx.authService.exportUserArchiveZip(uid, md, snap);
                Map<String, Object> arch = new LinkedHashMap<>();
                arch.put("archiveSizeBytes", zip.length);
                arch.put("format", "application/zip");
                arch.put("contentBase64", Base64.getEncoder().encodeToString(zip));
                return okJson(arch);
            }

            // 书架、秒传解析与网页剪藏
            if ("GET".equals(m) && "/api/v1/bookshelf".equals(path)) {
                boolean recycle = "true".equalsIgnoreCase(query.get("deleted"));
                return okJson(ctx.bookService.listBookshelf(uid, recycle));
            }
            if ("POST".equals(m) && "/api/v1/books/pre-upload".equals(path)) {
                Map<String, Object> body = JsonUtil.parseObject(rawBody);
                return okJson(ctx.bookService.preUpload(
                        uid, JsonUtil.str(body, "filename", "untitled.epub"),
                        JsonUtil.str(body, "format", "EPUB"),
                        JsonUtil.str(body, "fileHash", ""),
                        JsonUtil.longVal(body, "fileSize", 0L)
                ));
            }
            if ("POST".equals(m) && path.matches("^/api/v1/books/\\d+/complete$")) {
                long bookId = parseLongParam(path.split("/")[4], "bookId");
                Map<String, Object> body = JsonUtil.parseObject(rawBody);
                String b64 = JsonUtil.str(body, "contentBase64", "");
                byte[] raw;
                if (b64.isBlank()) {
                    raw = JsonUtil.str(body, "rawContent", "").getBytes(StandardCharsets.UTF_8);
                } else {
                    try {
                        raw = Base64.getDecoder().decode(b64);
                    } catch (IllegalArgumentException e) {
                        throw new BizException(ErrorCode.BAD_REQUEST, "contentBase64 编码格式非法");
                    }
                }
                Book parsed = ctx.bookService.completeUploadAndParse(uid, bookId, raw);
                return okJson(parsed.toMap());
            }
            if ("POST".equals(m) && "/api/v1/clipper/import".equals(path)) {
                Map<String, Object> body = JsonUtil.parseObject(rawBody);
                Book clipped = ctx.bookService.clipWebArticle(uid,
                        JsonUtil.str(body, "url", ""), JsonUtil.str(body, "html", ""));
                return okJson(clipped.toMap());
            }
            if ("GET".equals(m) && path.matches("^/api/v1/books/\\d+/chapters$")) {
                long bookId = Long.parseLong(path.split("/")[4]);
                return okJson(ctx.bookService.getChapters(uid, bookId).stream().map(BookChapter::toMap).toList());
            }
            if ("GET".equals(m) && path.matches("^/api/v1/books/\\d+/search$")) {
                long bookId = Long.parseLong(path.split("/")[4]);
                return okJson(ctx.bookService.searchInBook(uid, bookId, query.getOrDefault("q", "")));
            }
            if ("PUT".equals(m) && path.matches("^/api/v1/books/\\d+/shelf$")) {
                long bookId = parseLongParam(path.split("/")[4], "bookId");
                Map<String, Object> body = JsonUtil.parseObject(rawBody);
                Boolean pinned = body.get("pinned") != null ? JsonUtil.boolVal(body, "pinned", false) : null;
                UserBookshelf sh = ctx.bookService.updateShelfCategoryAndPin(uid, bookId,
                        JsonUtil.str(body, "categoryName", null), pinned);
                return okJson(sh.toMap(ctx.bookService.getBookOrThrow(bookId)));
            }
            if ("GET".equals(m) && path.matches("^/api/v1/books/\\d+/recap$")) {
                long bookId = parseLongParam(path.split("/")[4], "bookId");
                long idleHours = parseLongParam(query.getOrDefault("idleHours", "72"), "idleHours");
                User u = ctx.authService.getUserOrThrow(uid);
                return okJson(ctx.syncEngine.getPreviouslyOnRecapAndEta(uid, bookId, u.getAvgReadingCpm(), idleHours));
            }
            if ("POST".equals(m) && path.matches("^/api/v1/books/\\d+/status$")) {
                long bookId = parseLongParam(path.split("/")[4], "bookId");
                Map<String, Object> body = JsonUtil.parseObject(rawBody);
                Integer rating = body.get("rating") != null ? JsonUtil.intVal(body, "rating", 5) : null;
                UserBookshelf sh = ctx.bookService.updateReadStatusAndReview(uid, bookId,
                        JsonUtil.str(body, "readStatus", ""), rating, JsonUtil.str(body, "shortReview", null));
                return okJson(sh.toMap(ctx.bookService.getBookOrThrow(bookId)));
            }
            if ("DELETE".equals(m) && path.matches("^/api/v1/books/\\d+$")) {
                long bookId = Long.parseLong(path.split("/")[4]);
                ctx.bookService.moveToRecycleBin(uid, bookId);
                return okJson(Map.of("bookId", bookId, "recycled", true, "retentionDays", 30));
            }
            if ("POST".equals(m) && path.matches("^/api/v1/books/\\d+/restore$")) {
                long bookId = Long.parseLong(path.split("/")[4]);
                ctx.bookService.restoreFromRecycleBin(uid, bookId);
                return okJson(Map.of("bookId", bookId, "restored", true));
            }
            if ("POST".equals(m) && path.matches("^/api/v1/books/\\d+/bookmarks$")) {
                long bookId = Long.parseLong(path.split("/")[4]);
                Map<String, Object> body = JsonUtil.parseObject(rawBody);
                return okJson(ctx.syncEngine.addBookmark(
                        uid, bookId, JsonUtil.intVal(body, "chapterIndex", 1),
                        JsonUtil.str(body, "locator", ""), JsonUtil.str(body, "label", "")));
            }
            if ("GET".equals(m) && path.matches("^/api/v1/books/\\d+/bookmarks$")) {
                long bookId = Long.parseLong(path.split("/")[4]);
                return okJson(ctx.syncEngine.listBookmarks(uid, bookId));
            }
            if ("DELETE".equals(m) && path.matches("^/api/v1/books/\\d+/bookmarks/\\d+$")) {
                String[] segs = path.split("/");
                boolean removed = ctx.syncEngine.removeBookmark(uid, Long.parseLong(segs[4]), Long.parseLong(segs[6]));
                return okJson(Map.of("removed", removed));
            }
            if ("GET".equals(m) && "/api/v1/search/global".equals(path)) {
                String q = query.getOrDefault("q", "").trim();
                String lower = q.toLowerCase(Locale.ROOT);
                Map<String, Object> hit = new LinkedHashMap<>();
                if (lower.isEmpty()) {
                    hit.put("books", List.of());
                    hit.put("annotations", List.of());
                    return okJson(hit);
                }
                hit.put("books", ctx.bookService.searchBooks(uid, q));
                hit.put("annotations", ctx.syncEngine.listUserAnnotations(uid, null).stream()
                        .filter(a -> (a.getQuoteText() != null && a.getQuoteText().toLowerCase(Locale.ROOT).contains(lower))
                                || (a.getNoteContent() != null && a.getNoteContent().toLowerCase(Locale.ROOT).contains(lower)))
                        .map(a -> a.toMap()).toList());
                return okJson(hit);
            }

            // 跨端增量同步
            if ("POST".equals(m) && "/api/v1/sync/push".equals(path)) {
                return okJson(ctx.syncEngine.push(uid, JsonUtil.parseObject(rawBody)));
            }
            if ("GET".equals(m) && "/api/v1/sync/pull".equals(path)) {
                long cursor = parseLongParam(query.getOrDefault("cursor", "0"), "cursor");
                return okJson(ctx.syncEngine.pull(uid, cursor));
            }

            // 笔记图谱、导出与 SM-2 闪卡复习
            if ("GET".equals(m) && "/api/v1/notes/graph".equals(path)) {
                return okJson(ctx.knowledgeGraphService.buildGraph(uid));
            }
            if ("GET".equals(m) && "/api/v1/annotations/export".equals(path)) {
                Long bookId = query.containsKey("bookId") ? parseLongParam(query.get("bookId"), "bookId") : null;
                return okJson(Map.of("format", "markdown", "content", ctx.knowledgeGraphService.exportMarkdown(uid, bookId)));
            }
            if ("GET".equals(m) && path.matches("^/api/v1/annotations/[^/]+/conflicts$")) {
                String uuid = decodeSegment(path.split("/")[4]);
                return okJson(ctx.syncEngine.listAnnotationConflicts(uid, uuid));
            }
            if ("POST".equals(m) && path.matches("^/api/v1/annotations/[^/]+/conflicts/\\d+/restore$")) {
                String[] segs = path.split("/");
                return okJson(ctx.syncEngine.restoreAnnotationConflict(uid, decodeSegment(segs[4]), parseIntParam(segs[6], "backupIndex")).toMap());
            }
            if ("POST".equals(m) && "/api/v1/review/cards".equals(path)) {
                Map<String, Object> body = JsonUtil.parseObject(rawBody);
                ReviewCard card = ctx.reviewService.createCard(uid,
                        JsonUtil.longVal(body, "bookId", 1001L),
                        JsonUtil.str(body, "annotationUuid", null),
                        JsonUtil.str(body, "cardType", "QA"),
                        JsonUtil.str(body, "frontContent", ""),
                        JsonUtil.str(body, "backContent", ""));
                return okJson(card.toMap());
            }
            if ("GET".equals(m) && "/api/v1/review/today".equals(path)) {
                return okJson(ctx.reviewService.getTodayDueQueue(uid, LocalDate.now()));
            }
            if ("POST".equals(m) && path.matches("^/api/v1/review/cards/[^/]+/submit$")) {
                String uuid = decodeSegment(path.split("/")[5]);
                Map<String, Object> body = JsonUtil.parseObject(rawBody);
                ReviewCard updated = ctx.reviewService.submitReview(uid, uuid,
                        JsonUtil.intVal(body, "rating", 3),
                        JsonUtil.intVal(body, "durationMs", 4000), LocalDate.now());
                return okJson(updated.toMap());
            }

            // AI 伴读 SSE 流式接口
            if ("POST".equals(m) && "/api/v1/ai/chat/stream".equals(path)) {
                Map<String, Object> body = JsonUtil.parseObject(rawBody);
                List<AiCompanionService.SseFrame> frames = ctx.aiCompanionService.streamChat(
                        uid, JsonUtil.longVal(body, "bookId", 1001L),
                        JsonUtil.intVal(body, "chapterIndex", 1),
                        JsonUtil.str(body, "sceneType", "QA"),
                        JsonUtil.str(body, "quoteText", ""),
                        JsonUtil.str(body, "question", ""),
                        JsonUtil.boolVal(body, "simulateFailure", false)
                );
                StringBuilder sse = new StringBuilder();
                for (AiCompanionService.SseFrame f : frames) sse.append(f.toSseText());
                return new HttpResult(200, "text/event-stream; charset=UTF-8", sse.toString());
            }

            // 防剧透共读与统计激励
            if ("POST".equals(m) && "/api/v1/clubs".equals(path)) {
                Map<String, Object> body = JsonUtil.parseObject(rawBody);
                ReadingClub club = ctx.clubAndStatsService.createClub(uid,
                        JsonUtil.longVal(body, "bookId", 1001L),
                        JsonUtil.str(body, "name", ""),
                        JsonUtil.str(body, "description", ""),
                        JsonUtil.boolVal(body, "spoilerGuardEnabled", true));
                return okJson(club.toMap());
            }
            if ("POST".equals(m) && "/api/v1/clubs/join".equals(path)) {
                Map<String, Object> body = JsonUtil.parseObject(rawBody);
                return okJson(ctx.clubAndStatsService.joinClubByCode(uid, JsonUtil.str(body, "inviteCode", "")).toMap());
            }
            if ("POST".equals(m) && path.matches("^/api/v1/clubs/\\d+/posts$")) {
                long clubId = parseLongParam(path.split("/")[4], "clubId");
                Map<String, Object> body = JsonUtil.parseObject(rawBody);
                Integer chap = body.get("unlockChapterIndex") != null ? JsonUtil.intVal(body, "unlockChapterIndex", 1) : null;
                ClubPost post = ctx.clubAndStatsService.publishPost(uid, clubId,
                        JsonUtil.str(body, "quoteText", ""), JsonUtil.str(body, "content", ""), chap);
                return okJson(post.toDto(false));
            }
            if ("GET".equals(m) && path.matches("^/api/v1/clubs/\\d+/posts$")) {
                long clubId = parseLongParam(path.split("/")[4], "clubId");
                return okJson(ctx.clubAndStatsService.listClubPosts(uid, clubId));
            }
            if ("GET".equals(m) && path.matches("^/api/v1/clubs/\\d+/posts/\\d+$")) {
                String[] segs = path.split("/");
                return okJson(ctx.clubAndStatsService.revealSingleSpoilerPost(uid,
                        parseLongParam(segs[4], "clubId"), parseLongParam(segs[6], "postId")));
            }
            if ("POST".equals(m) && "/api/v1/stats/heartbeat".equals(path)) {
                Map<String, Object> body = JsonUtil.parseObject(rawBody);
                return okJson(ctx.clubAndStatsService.recordReadingHeartbeat(
                        uid, JsonUtil.intVal(body, "deltaSeconds", 60),
                        JsonUtil.intVal(body, "wordsRead", 350), LocalDate.now()));
            }
            if ("GET".equals(m) && "/api/v1/stats/dashboard".equals(path)) {
                return okJson(ctx.clubAndStatsService.getDashboard(uid, LocalDate.now()));
            }
            if ("GET".equals(m) && "/api/v1/stats/weekly-digest".equals(path)) {
                return okJson(ctx.clubAndStatsService.getWeeklyDigest(uid, LocalDate.now()));
            }
            if ("POST".equals(m) && "/api/v1/stats/freeze/use".equals(path)) {
                Map<String, Object> body = JsonUtil.parseObject(rawBody);
                String dateStr = JsonUtil.str(body, "date", "");
                LocalDate targetDate = LocalDate.now();
                if (!dateStr.isBlank()) {
                    try {
                        targetDate = LocalDate.parse(dateStr.trim());
                    } catch (Exception e) {
                        throw new BizException(ErrorCode.BAD_REQUEST, "date 格式非法，应为 YYYY-MM-DD");
                    }
                }
                boolean used = ctx.clubAndStatsService.applyStreakFreezeIfMissed(uid, targetDate);
                User u = ctx.authService.getUserOrThrow(uid);
                return okJson(Map.of("used", used, "streakFreezeRemaining", u.getStreakFreezeCount()));
            }
            if ("POST".equals(m) && "/api/v1/stats/pomodoro/complete".equals(path)) {
                Map<String, Object> body = JsonUtil.parseObject(rawBody);
                return okJson(ctx.clubAndStatsService.completePomodoroSession(
                        uid, JsonUtil.intVal(body, "focusMinutes", 25), LocalDate.now()));
            }

            // 后台管理端点（强制 ADMIN 鉴权，基于实时用户角色）
            if ("GET".equals(m) && "/api/v1/admin/overview".equals(path)) {
                return okJson(ctx.adminService.getSystemOverview(activeRole));
            }
            if ("POST".equals(m) && path.matches("^/api/v1/admin/audit/posts/\\d+$")) {
                long postId = parseLongParam(path.split("/")[6], "postId");
                Map<String, Object> body = JsonUtil.parseObject(rawBody);
                ClubPost moderated = ctx.adminService.auditClubPost(uid, activeRole, postId,
                        JsonUtil.boolVal(body, "approve", false), JsonUtil.str(body, "reason", ""));
                return okJson(moderated.toDto(false));
            }

            return errJson(404, ErrorCode.ENTITY_NOT_FOUND, "未匹配的接口路径: " + path);
        } catch (BizException be) {
            return errJson(mapHttpStatus(be.getErrorCode()), be.getErrorCode(), be.getMessage());
        } catch (Exception e) {
            // 不向客户端回显内部异常细节，只记录到服务端日志（日志中去掉查询串）
            String logPath = fullPath == null ? "/" : fullPath.split("\\?", 2)[0];
            System.err.println("[joyread] 未处理异常 " + method + " " + logPath + ": " + e);
            e.printStackTrace();
            return errJson(500, ErrorCode.INTERNAL_ERROR, ErrorCode.INTERNAL_ERROR.getMessage());
        }
    }

    private JwtTokenProvider.TokenClaims authenticate(Map<String, String> headers) {
        String auth = null;
        for (Map.Entry<String, String> e : headers.entrySet()) {
            if ("authorization".equalsIgnoreCase(e.getKey())) {
                auth = e.getValue();
                break;
            }
        }
        if (auth == null || auth.length() < 7 || !auth.regionMatches(true, 0, "Bearer ", 0, 7)) {
            throw new BizException(ErrorCode.TOKEN_EXPIRED, "缺少 Authorization Bearer 令牌");
        }
        return ctx.jwtProvider.verify(auth.substring(7).trim(), "ACCESS");
    }

    private long parseLongParam(String raw, String name) {
        try {
            return Long.parseLong(raw.trim());
        } catch (Exception e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "参数格式非法: " + name);
        }
    }

    private int parseIntParam(String raw, String name) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (Exception e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "参数格式非法: " + name);
        }
    }

    private String decodeSegment(String seg) {
        try {
            return URLDecoder.decode(seg, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "路径参数编码非法");
        }
    }

    private HttpResult okJson(Object data) {
        return new HttpResult(200, "application/json; charset=UTF-8", JsonUtil.stringify(ApiResponse.ok(data).toMap()));
    }

    private HttpResult errJson(int status, ErrorCode ec, String msg) {
        return new HttpResult(status, "application/json; charset=UTF-8", JsonUtil.stringify(ApiResponse.fail(ec, msg).toMap()));
    }

    private int mapHttpStatus(ErrorCode ec) {
        int c = ec.getCode();
        if (c == 200) return 200;
        if (c >= 40000 && c < 40100) return 400;
        if (c >= 40100 && c < 40200) return 401;
        if (c >= 40300 && c < 40400) return 403;
        if (c >= 40400 && c < 40500) return 404;
        if (c >= 40900 && c < 41000) return 409;
        if (c >= 50300) return 503;
        return 500;
    }

    private Map<String, String> parseQuery(String raw) {
        Map<String, String> m = new LinkedHashMap<>();
        if (raw == null || raw.isBlank()) return m;
        try {
            for (String pair : raw.split("&")) {
                int idx = pair.indexOf('=');
                if (idx > 0) {
                    m.put(URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8),
                          URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8));
                }
            }
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "查询参数编码非法");
        }
        return m;
    }
}
