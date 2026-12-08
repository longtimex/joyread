package com.joyread.module.ai;

import com.joyread.common.BizException;
import com.joyread.common.ErrorCode;
import com.joyread.common.JsonUtil;
import com.joyread.module.auth.AuthService;
import com.joyread.module.auth.User;
import com.joyread.module.book.Book;
import com.joyread.module.book.BookChapter;
import com.joyread.module.book.BookService;

import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

/**
 * AI 智能伴读与上下文 RAG 流式问答服务（FR-05，对齐 SDS 图 3.3.4）：
 * - 防幻觉 System Prompt 构建 + Top-3 章节切片召回 + 7 天章节摘要缓存 + SSE 帧输出 + 故障熔断配额回滚
 */
public class AiCompanionService {
    private final AuthService authService;
    private final BookService bookService;
    private final AiQuotaLuaGuard quotaGuard;
    private final BookChunkRetriever retriever = new BookChunkRetriever();
    private final AtomicLong sessionIdGen = new AtomicLong(900);
    private final List<Map<String, Object>> sessions = Collections.synchronizedList(new ArrayList<>());

    public record SseFrame(String event, Map<String, Object> data) {
        public String toSseText() {
            return "event: " + event + "\ndata: " + JsonUtil.stringify(data) + "\n\n";
        }
    }

    public AiCompanionService(AuthService authService, BookService bookService, AiQuotaLuaGuard quotaGuard) {
        this.authService = authService;
        this.bookService = bookService;
        this.quotaGuard = quotaGuard;
    }

    /** 生成防幻觉结构化 System Prompt（严格对齐 SDS 5.3 模板） */
    public String buildAntiHallucinationPrompt(Book book, int chapterIndex, String chapterTitle,
                                               List<BookChapter> chunks, String quote, String question) {
        StringBuilder sb = new StringBuilder();
        sb.append("你是悦读云智能伴读助手。当前书籍：《").append(book.getTitle())
          .append("》（作者：").append(book.getAuthor()).append("），用户正阅读第 ")
          .append(chapterIndex).append(" 章《").append(chapterTitle).append("》。")
          .append("请严格优先依据下方【原文参考切片】回答用户问题，核心结论后使用 [出处: 第X章] 标明依据；")
          .append("若原文未提及，请先明确说明“当前已检索原文未直接提及”。\n【原文参考切片】\n");
        for (BookChapter ch : chunks) {
            String excerpt = ch.getPlainTextExcerpt();
            if (excerpt.length() > 600) excerpt = excerpt.substring(0, 600);
            sb.append("- 第").append(ch.getChapterIndex()).append("章《").append(ch.getTitle()).append("》：").append(excerpt).append("\n");
        }
        if (quote != null && !quote.isBlank()) {
            sb.append("【划选原文】").append(quote).append("\n");
        }
        sb.append("【读者提问】").append(question);
        return sb.toString();
    }

    /**
     * 执行流式伴读请求，输出标准 SSE 帧序列（meta -> delta* -> done，故障时回滚配额返回 error）
     */
    public List<SseFrame> streamChat(long userId, long bookId, int chapterIndex, String sceneType,
                                     String quoteText, String question, boolean simulateUpstreamFailure) {
        User user = authService.getUserOrThrow(userId);
        Book book = bookService.getBookOrThrow(bookId);
        List<BookChapter> chapters = bookService.getChapters(userId, bookId);
        BookChapter currentChap = chapters.stream()
                .filter(c -> c.getChapterIndex() == chapterIndex)
                .findFirst()
                .orElse(chapters.isEmpty() ? null : chapters.get(0));

        // 1. 章节摘要命中 7 天缓存直接秒返（不额外消耗配额；仅限未携带特定划选原文的纯摘要请求）
        if ("SUMMARY".equalsIgnoreCase(sceneType) && (quoteText == null || quoteText.isBlank())
                && currentChap != null && currentChap.hasFreshSummaryCache()) {
            long sid = sessionIdGen.incrementAndGet();
            String cachedSummary = currentChap.getSummaryCache();
            String content = cachedSummary.contains("[出处:")
                    ? cachedSummary
                    : (cachedSummary + " [出处: 第" + currentChap.getChapterIndex() + "章]");
            return List.of(
                    new SseFrame("meta", Map.of("sessionId", sid, "cacheHit", true,
                            "citations", List.of(Map.of("chapterIndex", currentChap.getChapterIndex(), "title", currentChap.getTitle())))),
                    new SseFrame("delta", Map.of("content", content)),
                    new SseFrame("done", Map.of("promptTokens", 0, "completionTokens", 0,
                            "quotaRemaining", quotaGuard.getRemaining(userId, user.getAiQuotaDaily())))
            );
        }

        // 2. 原子扣减限流与每日配额（保留租约以防跨午夜回滚错位）
        AiQuotaLuaGuard.QuotaLease lease = quotaGuard.tryAcquireLease(userId, user.getAiQuotaDaily());
        int remaining = lease.remaining();
        try {
            if (simulateUpstreamFailure) {
                throw new BizException(ErrorCode.AI_SERVICE_UNAVAILABLE);
            }
            List<BookChapter> topChunks = retriever.retrieveTop3Chunks(chapters, chapterIndex,
                    (quoteText == null ? "" : quoteText) + " " + (question == null ? "" : question));
            String chapTitle = currentChap != null ? currentChap.getTitle() : ("第" + chapterIndex + "章");
            String prompt = buildAntiHallucinationPrompt(book, chapterIndex, chapTitle, topChunks, quoteText, question);

            // 生成基于召回切片的确定性语境回答（生产环境替换为 OpenAI Compatible WebClient 流式调用）
            BookChapter primary = topChunks.isEmpty() ? currentChap : topChunks.get(0);
            int citeIdx = primary != null ? primary.getChapterIndex() : chapterIndex;
            String citeTitle = primary != null ? primary.getTitle() : chapTitle;
            String basis = (primary != null && !primary.getPlainTextExcerpt().isBlank())
                    ? primary.getPlainTextExcerpt().substring(0, Math.min(80, primary.getPlainTextExcerpt().length()))
                    : "当前章节核心论述";

            String part1 = "结合《" + book.getTitle() + "》" + citeTitle + "原文内容：“" + basis + "” ";
            String part2 = "针对您的问题，核心要点在于通过结构化抽象与分步验证降低理解复杂度 [出处: 第" + citeIdx + "章]。";
            String fullAnswer = part1 + part2;

            if ("SUMMARY".equalsIgnoreCase(sceneType) && (quoteText == null || quoteText.isBlank()) && currentChap != null) {
                currentChap.setSummaryCache(fullAnswer);
            }

            long sid = sessionIdGen.incrementAndGet();
            int promptTokens = Math.max(80, prompt.length() / 2);
            int compTokens = Math.max(40, fullAnswer.length() / 2);

            Map<String, Object> rec = new LinkedHashMap<>();
            rec.put("sessionId", sid);
            rec.put("userId", userId);
            rec.put("bookId", bookId);
            rec.put("chapterIndex", chapterIndex);
            rec.put("sceneType", sceneType == null ? "QA" : sceneType);
            rec.put("question", question);
            rec.put("answer", fullAnswer);
            rec.put("promptTokens", promptTokens);
            rec.put("completionTokens", compTokens);
            synchronized (sessions) {
                sessions.add(rec);
                if (sessions.size() > 5000) {
                    sessions.subList(0, sessions.size() - 5000).clear();
                }
            }

            List<Map<String, Object>> citations = topChunks.stream()
                    .map(c -> Map.<String, Object>of("chapterIndex", c.getChapterIndex(), "title", c.getTitle()))
                    .toList();

            return List.of(
                    new SseFrame("meta", Map.of("sessionId", sid, "cacheHit", false, "citations", citations)),
                    new SseFrame("delta", Map.of("content", part1)),
                    new SseFrame("delta", Map.of("content", part2)),
                    new SseFrame("done", Map.of("promptTokens", promptTokens, "completionTokens", compTokens, "quotaRemaining", remaining))
            );
        } catch (RuntimeException ex) {
            // 故障熔断：按租约精确退还当次预扣配额
            quotaGuard.rollbackQuota(userId, lease);
            if (ex instanceof BizException be && be.getErrorCode() == ErrorCode.AI_SERVICE_UNAVAILABLE) {
                return List.of(new SseFrame("error", Map.of(
                        "code", ErrorCode.AI_SERVICE_UNAVAILABLE.getCode(),
                        "message", ErrorCode.AI_SERVICE_UNAVAILABLE.getMessage(),
                        "quotaRemaining", quotaGuard.getRemaining(userId, user.getAiQuotaDaily())
                )));
            }
            throw ex;
        }
    }

    public int getTotalSessions() { return sessions.size(); }
    public int getTotalTokensUsed() {
        synchronized (sessions) {
            return sessions.stream()
                    .mapToInt(s -> ((Number) s.get("promptTokens")).intValue() + ((Number) s.get("completionTokens")).intValue())
                    .sum();
        }
    }
    public AiQuotaLuaGuard getQuotaGuard() { return quotaGuard; }
}
