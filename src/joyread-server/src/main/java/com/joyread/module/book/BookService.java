package com.joyread.module.book;

import com.joyread.common.*;
import com.joyread.module.auth.AuthService;
import com.joyread.module.auth.User;
import com.joyread.store.BookRepository;
import com.joyread.store.ChapterRepository;
import com.joyread.store.ObjectStorage;
import com.joyread.store.Repositories;
import com.joyread.store.ShelfRepository;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 书架、SHA-256 秒传、异步解析、网页剪藏与 Ctrl+K 检索核心服务（FR-02）
 *
 * <p>持久化改造后：书籍、章节、书架全部经由 Repository 读写；
 * 「UPLOADING → PARSING」状态推进改用仓储的条件更新（{@code markParsingIfUploading}），
 * 对应方案 5.5 中把 {@code synchronized(book)} 换成数据库条件更新的要求。</p>
 */
public class BookService {
    private static final long MAX_FILE_SIZE = 100L * 1024 * 1024;

    private final AuthService authService;
    private final DomainEventBus eventBus;
    private final WebClipperService clipperService;
    private final List<BookParserStrategy> parsers;
    private final BookRepository books;
    private final ChapterRepository chapters;
    private final ShelfRepository shelves;
    private final ObjectStorage objects;


    public BookService(Repositories repo, AuthService authService, DomainEventBus eventBus,
                       WebClipperService clipperService) {
        this.authService = authService;
        this.eventBus = eventBus;
        this.clipperService = clipperService;
        this.books = repo.books;
        this.chapters = repo.chapters;
        this.shelves = repo.shelves;
        this.objects = repo.objects;
        this.parsers = List.of(
                new BookParserStrategy.EpubParser(),
                new BookParserStrategy.PdfParser(),
                new BookParserStrategy.TxtParser()
        );
    }

    /** 预置公版经典试读书（供管理员维护与新用户 3 分钟冷启动） */
    public Book seedPublicSampleBook(long fixedId, String title, String author, String fileHash, List<BookChapter> chapters) {
        String normalizedHash = fileHash == null ? "" : fileHash.trim().toLowerCase(Locale.ROOT);
        Book b = new Book(fixedId, title, author, Book.BookFormat.EPUB, normalizedHash, 512_000L, "public/" + fixedId + ".epub", 1L);
        b.setPublicSample(true);
        b.setParseStatus(Book.ParseStatus.READY);
        b.setTotalChapters(chapters.size());
        b.setTotalWords(chapters.stream().mapToInt(BookChapter::getWordCount).sum());
        books.insert(b);
        this.chapters.replaceBookChapters(fixedId, chapters);
        return b;
    }

    public void attachPublicSamplesToUser(long userId) {
        books.findReadyPublicSamples()
                .forEach(b -> addToBookshelf(userId, b.getId(), "公版试读"));
    }

    /** FR-02-1: 预上传校验与 SHA-256 秒传判定 */
    public Map<String, Object> preUpload(long userId, String filename, String formatStr, String sha256, long fileSize) {
        if (fileSize <= 0 || fileSize > MAX_FILE_SIZE) {
            throw new BizException(ErrorCode.FILE_TOO_LARGE);
        }
        if (sha256 == null || !sha256.trim().matches("^[a-fA-F0-9]{64}$")) {
            throw new BizException(ErrorCode.BAD_REQUEST, "fileHash 必须为 64 位十六进制 SHA-256 摘要");
        }
        String normalizedHash = sha256.trim().toLowerCase(Locale.ROOT);
        User user = authService.getUserOrThrow(userId);
        Book.BookFormat format = parseFormat(formatStr);
        Book existing = books.findByFileHash(normalizedHash).orElse(null);
        Map<String, Object> res = new LinkedHashMap<>();
        if (existing != null && existing.getParseStatus() == Book.ParseStatus.READY) {
            UserBookshelf shelf = addToBookshelf(userId, existing.getId(), "默认书架");
            res.put("instantHit", true);
            res.put("bookId", existing.getId());
            res.put("shelfId", shelf.getId());
            res.put("parseStatus", existing.getParseStatus().name());
            return res;
        }
        synchronized (user) {
            if (user.getStorageUsedBytes() + fileSize > user.getStorageQuotaBytes()) {
                throw new BizException(ErrorCode.STORAGE_QUOTA_EXCEEDED);
            }
            user.setStorageUsedBytes(user.getStorageUsedBytes() + fileSize);
            authService.persistUser(user);
        }
        String safeName = (filename == null || filename.isBlank()) ? ("untitled." + format.name().toLowerCase(Locale.ROOT)) : filename.trim();
        String title = safeName.replaceAll("(?i)\\.(epub|pdf|txt)$", "");
        if (title.isBlank()) title = "未命名书籍";
        // 对象 Key 用 UUID，避免依赖尚未分配的自增主键
        String objectKey = "u" + userId + "/" + UUID.randomUUID() + "." + format.name().toLowerCase(Locale.ROOT);
        Book book = new Book(0L, title, "未知作者", format, normalizedHash, fileSize, objectKey, userId);
        books.insert(book);
        long id = book.getId();
        addToBookshelf(userId, id, "默认书架");

        res.put("instantHit", false);
        res.put("bookId", id);
        // MinIO 后端返回预签名 PUT 直传地址；内存后端为 memory:// 占位（走服务端中转）
        res.put("uploadUrl", objects.presignedPutUrl(objectKey, java.time.Duration.ofMinutes(15)));
        res.put("parseStatus", book.getParseStatus().name());
        return res;
    }

    /** FR-02-2: 上传完成回调，执行上传者归属/状态校验、SHA-256 校验、魔数校验、策略解析、XSS 消毒与事件通知 */
    public Book completeUploadAndParse(long userId, long bookId, byte[] rawBytes) {
        Book book = getBookOrThrow(bookId);
        if (book.getUploaderId() != userId) {
            throw new BizException(ErrorCode.FORBIDDEN, "仅原始上传者可提交该书籍的解析任务");
        }
        if (!books.markParsingIfUploading(bookId)) {
            throw new BizException(ErrorCode.BAD_REQUEST, "该书籍不处于待解析状态，禁止重复提交");
        }
        book.setParseStatus(Book.ParseStatus.PARSING);

        if (rawBytes == null || rawBytes.length == 0 || rawBytes.length > MAX_FILE_SIZE) {
            failBook(userId, book, "上传内容为空或超过 100MB 限制");
            throw new BizException(ErrorCode.FILE_TOO_LARGE);
        }
        String actualHash = PasswordHasher.sha256Hex(rawBytes);
        if (!actualHash.equalsIgnoreCase(book.getFileHash())) {
            failBook(userId, book, "文件内容 SHA-256 与预上传声明不一致");
            throw new BizException(ErrorCode.BAD_REQUEST, "文件内容校验失败：SHA-256 不匹配");
        }
        // 原文件落对象存储：后续重解析、下载与迁移都以对象存储为唯一来源
        try {
            objects.put(book.getObjectKey(), rawBytes, contentTypeOf(book.getFormat()));
        } catch (BizException ex) {
            failBook(userId, book, "对象存储写入失败：" + ex.getMessage());
            throw ex;
        }
        try {
            BookParserStrategy parser = parsers.stream()
                    .filter(p -> p.supports(book.getFormat()))
                    .findFirst()
                    .orElseThrow(() -> new BizException(ErrorCode.BAD_REQUEST, "不支持的电子书格式"));
            BookParserStrategy.ParsedBook parsed = parser.parse(book.getTitle(), rawBytes);
            List<BookChapter> chs = new ArrayList<>();
            for (BookParserStrategy.ParsedChapter pc : parsed.chapters()) {
                chs.add(new BookChapter(0L, book.getId(),
                        pc.chapterIndex(), pc.title(), pc.startLocator(), pc.plainText(), null));
            }
            chapters.replaceBookChapters(book.getId(), chs);
            book.setAuthor(parsed.author());
            book.setTotalChapters(chs.size());
            book.setTotalWords(parsed.totalWords());
            book.setCoverUrl("/covers/" + book.getId() + ".png");
            book.setParseStatus(Book.ParseStatus.READY);
            book.setParseError(null);
            books.update(book);
            eventBus.publish(new DomainEventBus.BookParsedEvent(book.getId(), userId, book.getTitle(), true));
            return book;
        } catch (BizException ex) {
            failBook(userId, book, ex.getMessage());
            eventBus.publish(new DomainEventBus.BookParsedEvent(book.getId(), userId, book.getTitle(), false));
            throw ex;
        }
    }

    /** 从对象存储回读原文件并重新解析（用于解析失败重试、跨实例恢复与格式升级）。 */
    public Book reparseFromStorage(long userId, long bookId) {
        Book book = getBookForUser(userId, bookId);
        byte[] bytes;
        try {
            bytes = objects.get(book.getObjectKey());
        } catch (BizException ex) {
            throw new BizException(ErrorCode.ENTITY_NOT_FOUND, "对象存储中找不到该书原文件：" + book.getObjectKey());
        }
        BookParserStrategy parser = parsers.stream()
                .filter(p -> p.supports(book.getFormat()))
                .findFirst()
                .orElseThrow(() -> new BizException(ErrorCode.BAD_REQUEST, "不支持的电子书格式"));
        BookParserStrategy.ParsedBook parsed = parser.parse(book.getTitle(), bytes);
        List<BookChapter> chs = new ArrayList<>();
        for (BookParserStrategy.ParsedChapter pc : parsed.chapters()) {
            chs.add(new BookChapter(0L, book.getId(), pc.chapterIndex(), pc.title(), pc.startLocator(), pc.plainText(), null));
        }
        chapters.replaceBookChapters(book.getId(), chs);
        book.setAuthor(parsed.author());
        book.setTotalChapters(chs.size());
        book.setTotalWords(parsed.totalWords());
        book.setParseStatus(Book.ParseStatus.READY);
        book.setParseError(null);
        books.update(book);
        return book;
    }

    private String contentTypeOf(Book.BookFormat format) {
        return switch (format) {
            case EPUB -> "application/epub+zip";
            case PDF -> "application/pdf";
            case TXT -> "text/plain; charset=utf-8";
        };
    }

    private void failBook(long userId, Book book, String reason) {
        refundStorageOnFailure(userId, book);
        book.setParseStatus(Book.ParseStatus.FAILED);
        book.setParseError(reason);
        books.update(book);
    }

    private void refundStorageOnFailure(long userId, Book book) {
        try {
            User user = authService.getUserOrThrow(userId);
            user.setStorageUsedBytes(Math.max(0L, user.getStorageUsedBytes() - book.getFileSize()));
            authService.persistUser(user);
        } catch (Exception ignored) {
        }
    }

    /** FR-02-4: 网页长文一键剪藏封装标准 EPUB 并复用全套解析入库 */
    public Book clipWebArticle(long userId, String url, String rawHtml) {
        WebClipperService.ClippedEpub clipped = clipperService.extractAndPackEpub(url, rawHtml);
        String sha256 = PasswordHasher.sha256Hex(clipped.epubBytes());
        Map<String, Object> pre = preUpload(userId, clipped.title() + ".epub", "EPUB", sha256, clipped.epubBytes().length);
        long bookId = ((Number) pre.get("bookId")).longValue();
        UserBookshelf shelf = getShelfItem(userId, bookId);
        if (shelf != null) {
            shelf.setCategoryName("稍后阅读");
            shelves.update(shelf);
        }
        if (Boolean.TRUE.equals(pre.get("instantHit"))) {
            return getBookOrThrow(bookId);
        }
        return completeUploadAndParse(userId, bookId, clipped.epubBytes());
    }

    public UserBookshelf addToBookshelf(long userId, long bookId, String category) {
        Optional<UserBookshelf> existing = shelves.findByUserAndBook(userId, bookId);
        if (existing.isPresent()) {
            UserBookshelf shelf = existing.get();
            if (shelf.isDeleted()) {
                shelf.setDeleted(false);
                shelves.update(shelf);
            }
            return shelf;
        }
        UserBookshelf created = new UserBookshelf(0L, userId, bookId, category);
        shelves.insert(created);
        return created;
    }

    public List<Map<String, Object>> listBookshelf(long userId, boolean includeDeleted) {
        return new ArrayList<>(shelves.listByUser(userId, includeDeleted)).stream()
                .sorted(Comparator
                        .comparing(UserBookshelf::isPinned).reversed()
                        .thenComparing(s -> s.getLastReadAt() == null ? 0L : s.getLastReadAt(), Comparator.reverseOrder()))
                .map(s -> s.toMap(books.findById(s.getBookId()).orElse(null)))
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
        shelves.update(shelf);
        return shelf;
    }

    /** 体验增强：书内全章节全文检索与上下文高亮片段定位（供阅读器内 Ctrl+F 快速跳转） */
    public List<Map<String, Object>> searchInBook(long userId, long bookId, String keyword) {
        String q = keyword == null ? "" : keyword.trim();
        if (q.isEmpty()) return List.of();
        Pattern pat = Pattern.compile(Pattern.quote(q), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        List<BookChapter> chapterList = getChapters(userId, bookId);
        List<Map<String, Object>> results = new ArrayList<>();
        for (BookChapter ch : chapterList) {
            String text = ch.getPlainTextExcerpt() == null ? "" : ch.getPlainTextExcerpt();
            Matcher matcher = pat.matcher(text);
            if (!matcher.find()) continue;

            int firstStart = matcher.start();
            int firstEnd = matcher.end();
            int count = 1;
            while (matcher.find()) {
                count++;
            }
            int start = Math.max(0, firstStart - 24);
            int end = Math.min(text.length(), firstEnd + 36);
            String before = text.substring(start, firstStart);
            String matched = text.substring(firstStart, firstEnd);
            String after = text.substring(firstEnd, end);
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
            try {
                shelf.setReadStatus(UserBookshelf.ReadStatus.valueOf(statusStr.trim().toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException e) {
                throw new BizException(ErrorCode.BAD_REQUEST, "阅读状态非法，仅支持 WANT/READING/FINISHED/ARCHIVED");
            }
        }
        if (rating != null) {
            if (rating < 1 || rating > 5) throw new BizException(ErrorCode.BAD_REQUEST, "评分范围须为 1~5 星");
            shelf.setRating(rating);
        }
        if (shortReview != null) shelf.setShortReview(shortReview);
        shelves.update(shelf);
        return shelf;
    }

    public void moveToRecycleBin(long userId, long bookId) {
        UserBookshelf shelf = requireShelfItem(userId, bookId);
        shelf.setDeleted(true);
        shelves.update(shelf);
    }

    public void restoreFromRecycleBin(long userId, long bookId) {
        UserBookshelf shelf = requireShelfItem(userId, bookId);
        shelf.setDeleted(false);
        shelves.update(shelf);
    }

    public List<BookChapter> getChapters(long userId, long bookId) {
        Book book = getBookOrThrow(bookId);
        ensureBookAccess(userId, book);
        return chapters.listByBook(bookId);
    }

    public List<Map<String, Object>> searchBooks(long userId, String keyword) {
        String q = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) return List.of();
        List<Map<String, Object>> hits = new ArrayList<>();
        for (UserBookshelf s : shelves.listByUser(userId, false)) {
            Book b = books.findById(s.getBookId()).orElse(null);
            if (b != null && (b.getTitle().toLowerCase(Locale.ROOT).contains(q)
                    || b.getAuthor().toLowerCase(Locale.ROOT).contains(q))) {
                hits.add(b.toMap());
            }
        }
        return hits;
    }

    public Book getBookOrThrow(long bookId) {
        return books.findById(bookId).orElseThrow(() -> new BizException(ErrorCode.BOOK_NOT_FOUND));
    }

    public Book getBookForUser(long userId, long bookId) {
        Book b = getBookOrThrow(bookId);
        ensureBookAccess(userId, b);
        return b;
    }

    public UserBookshelf getShelfItem(long userId, long bookId) {
        return shelves.findByUserAndBook(userId, bookId).orElse(null);
    }

    public UserBookshelf requireShelfItem(long userId, long bookId) {
        UserBookshelf s = getShelfItem(userId, bookId);
        if (s == null) throw new BizException(ErrorCode.BOOK_NOT_FOUND, "该书籍不在您的书架中");
        return s;
    }

    /** 书架对象被跨端进度流转修改后回写。 */
    public void persistShelf(UserBookshelf shelf) {
        shelves.update(shelf);
    }

    /** AI 章节摘要写回（只更新 summary_cache 字段）。 */
    public void persistChapterSummary(BookChapter chapter) {
        chapters.updateSummaryCache(chapter);
    }

    public Collection<Book> getAllBooks() { return books.findAll(); }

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
