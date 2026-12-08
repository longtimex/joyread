package com.joyread.module.book;

import com.joyread.common.*;
import com.joyread.module.auth.AuthService;
import com.joyread.module.auth.User;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 书架、SHA-256 秒传、异步解析、网页剪藏与 Ctrl+K 检索核心服务（FR-02）
 */
public class BookService {
    private static final long MAX_FILE_SIZE = 100L * 1024 * 1024;

    private final AuthService authService;
    private final DomainEventBus eventBus;
    private final WebClipperService clipperService;
    private final List<BookParserStrategy> parsers;

    private final AtomicLong bookIdGen = new AtomicLong(2000);
    private final AtomicLong chapterIdGen = new AtomicLong(1);
    private final AtomicLong shelfIdGen = new AtomicLong(1);

    private final Map<Long, Book> booksById = new ConcurrentHashMap<>();
    private final Map<String, Book> booksByHash = new ConcurrentHashMap<>();
    private final Map<Long, List<BookChapter>> chaptersByBook = new ConcurrentHashMap<>();
    private final Map<Long, List<UserBookshelf>> shelvesByUser = new ConcurrentHashMap<>();

    public BookService(AuthService authService, DomainEventBus eventBus, WebClipperService clipperService) {
        this.authService = authService;
        this.eventBus = eventBus;
        this.clipperService = clipperService;
        this.parsers = List.of(
                new BookParserStrategy.EpubParser(),
                new BookParserStrategy.PdfParser(),
                new BookParserStrategy.TxtParser()
        );
    }

    /** 预置公版经典试读书（供管理员维护与新用户 3 分钟冷启动） */
    public Book seedPublicSampleBook(long fixedId, String title, String author, String fileHash, List<BookChapter> chapters) {
        Book b = new Book(fixedId, title, author, Book.BookFormat.EPUB, fileHash, 512_000L, "public/" + fixedId + ".epub", 1L);
        b.setPublicSample(true);
        b.setParseStatus(Book.ParseStatus.READY);
        b.setTotalChapters(chapters.size());
        b.setTotalWords(chapters.stream().mapToInt(BookChapter::getWordCount).sum());
        booksById.put(b.getId(), b);
        booksByHash.put(b.getFileHash(), b);
        chaptersByBook.put(b.getId(), new ArrayList<>(chapters));
        return b;
    }

    public void attachPublicSamplesToUser(long userId) {
        booksById.values().stream()
                .filter(b -> b.isPublicSample() && b.getParseStatus() == Book.ParseStatus.READY)
                .forEach(b -> addToBookshelf(userId, b.getId(), "公版试读"));
    }

    /** FR-02-1: 预上传校验与 SHA-256 秒传判定 */
    public Map<String, Object> preUpload(long userId, String filename, String formatStr, String sha256, long fileSize) {
        if (fileSize <= 0 || fileSize > MAX_FILE_SIZE) {
            throw new BizException(ErrorCode.FILE_TOO_LARGE);
        }
        User user = authService.getUserOrThrow(userId);
        if (user.getStorageUsedBytes() + fileSize > user.getStorageQuotaBytes()) {
            throw new BizException(ErrorCode.STORAGE_QUOTA_EXCEEDED);
        }
        Book.BookFormat format = parseFormat(formatStr);
        Book existing = booksByHash.get(sha256);
        Map<String, Object> res = new LinkedHashMap<>();
        if (existing != null && existing.getParseStatus() == Book.ParseStatus.READY) {
            UserBookshelf shelf = addToBookshelf(userId, existing.getId(), "默认书架");
            res.put("instantHit", true);
            res.put("bookId", existing.getId());
            res.put("shelfId", shelf.getId());
            res.put("parseStatus", existing.getParseStatus().name());
            return res;
        }
        long id = bookIdGen.incrementAndGet();
        String title = filename.replaceAll("\\.(epub|pdf|txt)$", "");
        String objectKey = "u" + userId + "/" + id + "." + format.name().toLowerCase(Locale.ROOT);
        Book book = new Book(id, title, "未知作者", format, sha256, fileSize, objectKey, userId);
        booksById.put(id, book);
        booksByHash.put(sha256, book);
        addToBookshelf(userId, id, "默认书架");
        user.setStorageUsedBytes(user.getStorageUsedBytes() + fileSize);

        res.put("instantHit", false);
        res.put("bookId", id);
        res.put("uploadUrl", "http://minio:9000/joyread-private/" + objectKey + "?X-Amz-Expires=900");
        res.put("parseStatus", book.getParseStatus().name());
        return res;
    }

    /** FR-02-2: 上传完成回调，执行魔数校验、策略解析、XSS 消毒与事件通知 */
    public Book completeUploadAndParse(long userId, long bookId, byte[] rawBytes) {
        Book book = getBookOrThrow(bookId);
        ensureBookAccess(userId, book);
        book.setParseStatus(Book.ParseStatus.PARSING);
        try {
            BookParserStrategy parser = parsers.stream()
                    .filter(p -> p.supports(book.getFormat()))
                    .findFirst()
                    .orElseThrow(() -> new BizException(ErrorCode.BAD_REQUEST, "不支持的电子书格式"));
            BookParserStrategy.ParsedBook parsed = parser.parse(book.getTitle(), rawBytes);
            List<BookChapter> chs = new ArrayList<>();
            for (BookParserStrategy.ParsedChapter pc : parsed.chapters()) {
                chs.add(new BookChapter(chapterIdGen.incrementAndGet(), book.getId(),
                        pc.chapterIndex(), pc.title(), pc.startLocator(), pc.plainText(), null));
            }
            chaptersByBook.put(book.getId(), chs);
            book.setAuthor(parsed.author());
            book.setTotalChapters(chs.size());
            book.setTotalWords(parsed.totalWords());
            book.setCoverUrl("/covers/" + book.getId() + ".png");
            book.setParseStatus(Book.ParseStatus.READY);
            book.setParseError(null);
            eventBus.publish(new DomainEventBus.BookParsedEvent(book.getId(), userId, book.getTitle(), true));
            return book;
        } catch (BizException ex) {
            book.setParseStatus(Book.ParseStatus.FAILED);
            book.setParseError(ex.getMessage());
            eventBus.publish(new DomainEventBus.BookParsedEvent(book.getId(), userId, book.getTitle(), false));
            throw ex;
        }
    }

    /** FR-02-4: 网页长文一键剪藏封装标准 EPUB 并复用全套解析入库 */
    public Book clipWebArticle(long userId, String url, String rawHtml) {
        WebClipperService.ClippedEpub clipped = clipperService.extractAndPackEpub(url, rawHtml);
        String sha256 = PasswordHasher.sha256Hex(clipped.epubBytes());
        Map<String, Object> pre = preUpload(userId, clipped.title() + ".epub", "EPUB", sha256, clipped.epubBytes().length);
        long bookId = ((Number) pre.get("bookId")).longValue();
        UserBookshelf shelf = getShelfItem(userId, bookId);
        if (shelf != null) shelf.setCategoryName("稍后阅读");
        if (Boolean.TRUE.equals(pre.get("instantHit"))) {
            return getBookOrThrow(bookId);
        }
        return completeUploadAndParse(userId, bookId, clipped.epubBytes());
    }

    public UserBookshelf addToBookshelf(long userId, long bookId, String category) {
        List<UserBookshelf> list = shelvesByUser.computeIfAbsent(userId, k -> new ArrayList<>());
        synchronized (list) {
            for (UserBookshelf s : list) {
                if (s.getBookId() == bookId) {
                    s.setDeleted(false);
                    return s;
                }
            }
            UserBookshelf created = new UserBookshelf(shelfIdGen.incrementAndGet(), userId, bookId, category);
            list.add(created);
            return created;
        }
    }

    public List<Map<String, Object>> listBookshelf(long userId, boolean includeDeleted) {
        return shelvesByUser.getOrDefault(userId, List.of()).stream()
                .filter(s -> includeDeleted == s.isDeleted())
                .sorted(Comparator
                        .comparing(UserBookshelf::isPinned).reversed()
                        .thenComparing(s -> s.getLastReadAt() == null ? 0L : s.getLastReadAt(), Comparator.reverseOrder()))
                .map(s -> s.toMap(booksById.get(s.getBookId())))
                .toList();
    }

    /** 体验增强：置顶在读书籍与自定义书架分类调整 */
    public UserBookshelf updateShelfCategoryAndPin(long userId, long bookId, String categoryName, Boolean pinned) {
        UserBookshelf shelf = requireShelfItem(userId, bookId);
        if (categoryName != null && !categoryName.isBlank()) {
            shelf.setCategoryName(categoryName.trim().substring(0, Math.min(32, categoryName.trim().length())));
        }
        if (pinned != null) {
            shelf.setPinned(pinned);
        }
        return shelf;
    }

    /** 体验增强：书内全章节全文检索与上下文高亮片段定位（供阅读器内 Ctrl+F 快速跳转） */
    public List<Map<String, Object>> searchInBook(long userId, long bookId, String keyword) {
        String q = keyword == null ? "" : keyword.trim();
        if (q.isEmpty()) return List.of();
        String lowerQ = q.toLowerCase(Locale.ROOT);
        List<BookChapter> chapters = getChapters(userId, bookId);
        List<Map<String, Object>> results = new ArrayList<>();
        for (BookChapter ch : chapters) {
            String text = ch.getPlainTextExcerpt() == null ? "" : ch.getPlainTextExcerpt();
            String lowerText = text.toLowerCase(Locale.ROOT);
            int idx = lowerText.indexOf(lowerQ);
            if (idx < 0) continue;

            int count = 0;
            int cursor = 0;
            while ((cursor = lowerText.indexOf(lowerQ, cursor)) >= 0) {
                count++;
                cursor += lowerQ.length();
            }
            int start = Math.max(0, idx - 24);
            int end = Math.min(text.length(), idx + q.length() + 36);
            String before = text.substring(start, idx);
            String matched = text.substring(idx, idx + q.length());
            String after = text.substring(idx + q.length(), end);
            String snippet = (start > 0 ? "…" : "") + before + "【" + matched + "】" + after + (end < text.length() ? "…" : "");

            Map<String, Object> hit = new LinkedHashMap<>();
            hit.put("chapterIndex", ch.getChapterIndex());
            hit.put("chapterTitle", ch.getTitle());
            hit.put("locator", ch.getStartLocator());
            hit.put("matchCount", count);
            hit.put("snippet", snippet);
            results.add(hit);
        }
        return results;
    }

    public UserBookshelf updateReadStatusAndReview(long userId, long bookId, String statusStr, Integer rating, String shortReview) {
        UserBookshelf shelf = requireShelfItem(userId, bookId);
        if (statusStr != null && !statusStr.isBlank()) {
            shelf.setReadStatus(UserBookshelf.ReadStatus.valueOf(statusStr.toUpperCase(Locale.ROOT)));
        }
        if (rating != null) {
            if (rating < 1 || rating > 5) throw new BizException(ErrorCode.BAD_REQUEST, "评分范围须为 1~5 星");
            shelf.setRating(rating);
        }
        if (shortReview != null) shelf.setShortReview(shortReview);
        return shelf;
    }

    public void moveToRecycleBin(long userId, long bookId) {
        requireShelfItem(userId, bookId).setDeleted(true);
    }

    public void restoreFromRecycleBin(long userId, long bookId) {
        requireShelfItem(userId, bookId).setDeleted(false);
    }

    public List<BookChapter> getChapters(long userId, long bookId) {
        Book book = getBookOrThrow(bookId);
        ensureBookAccess(userId, book);
        return chaptersByBook.getOrDefault(bookId, List.of());
    }

    public List<Map<String, Object>> searchBooks(long userId, String keyword) {
        String q = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) return List.of();
        List<Map<String, Object>> hits = new ArrayList<>();
        for (UserBookshelf s : shelvesByUser.getOrDefault(userId, List.of())) {
            if (s.isDeleted()) continue;
            Book b = booksById.get(s.getBookId());
            if (b != null && (b.getTitle().toLowerCase(Locale.ROOT).contains(q)
                    || b.getAuthor().toLowerCase(Locale.ROOT).contains(q))) {
                hits.add(b.toMap());
            }
        }
        return hits;
    }

    public Book getBookOrThrow(long bookId) {
        Book b = booksById.get(bookId);
        if (b == null) throw new BizException(ErrorCode.BOOK_NOT_FOUND);
        return b;
    }

    public UserBookshelf getShelfItem(long userId, long bookId) {
        return shelvesByUser.getOrDefault(userId, List.of()).stream()
                .filter(s -> s.getBookId() == bookId).findFirst().orElse(null);
    }

    public UserBookshelf requireShelfItem(long userId, long bookId) {
        UserBookshelf s = getShelfItem(userId, bookId);
        if (s == null) throw new BizException(ErrorCode.BOOK_NOT_FOUND, "该书籍不在您的书架中");
        return s;
    }

    public Collection<Book> getAllBooks() { return booksById.values(); }

    private void ensureBookAccess(long userId, Book book) {
        if (book.isPublicSample() || book.getUploaderId() == userId) return;
        if (getShelfItem(userId, book.getId()) != null) return;
        throw new BizException(ErrorCode.FORBIDDEN, "无权访问他人私有电子书");
    }

    private Book.BookFormat parseFormat(String f) {
        try {
            return Book.BookFormat.valueOf(f.trim().toUpperCase(Locale.ROOT));
        } catch (Exception e) {
            throw new BizException(ErrorCode.BAD_REQUEST, "仅支持 EPUB / PDF / TXT 格式");
        }
    }
}
