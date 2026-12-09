package com.joyread.module.book;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 电子书实体与生命周期状态机（对齐 book 表及状态图 1）
 */
public class Book {
    public enum BookFormat { EPUB, PDF, TXT }
    public enum ParseStatus { UPLOADING, PARSING, READY, FAILED, BLOCKED }

    private long id;
    private String title;
    private String author;
    private final BookFormat format;
    private final String fileHash;
    private final long fileSize;
    private final String objectKey;
    private String coverUrl;
    private int totalWords;
    private int totalChapters;
    private boolean publicSample;
    private ParseStatus parseStatus;
    private String parseError;
    private final long uploaderId;
    private final long createdAt;

    public Book(long id, String title, String author, BookFormat format, String fileHash,
                long fileSize, String objectKey, long uploaderId) {
        this.id = id;
        this.title = title;
        this.author = (author == null || author.isBlank()) ? "未知作者" : author;
        this.format = format;
        this.fileHash = fileHash;
        this.fileSize = fileSize;
        this.objectKey = objectKey;
        this.uploaderId = uploaderId;
        this.parseStatus = ParseStatus.UPLOADING;
        this.createdAt = System.currentTimeMillis();
    }

    /** 持久化层回填：插入后由数据库自增主键赋值（业务代码请勿调用）。 */
    public void assignId(long id) { this.id = id; }

    public long getId() { return id; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getAuthor() { return author; }
    public void setAuthor(String author) { this.author = author; }
    public BookFormat getFormat() { return format; }
    public String getFileHash() { return fileHash; }
    public long getFileSize() { return fileSize; }
    public String getObjectKey() { return objectKey; }
    public String getCoverUrl() { return coverUrl; }
    public void setCoverUrl(String coverUrl) { this.coverUrl = coverUrl; }
    public int getTotalWords() { return totalWords; }
    public void setTotalWords(int totalWords) { this.totalWords = totalWords; }
    public int getTotalChapters() { return totalChapters; }
    public void setTotalChapters(int totalChapters) { this.totalChapters = totalChapters; }
    public boolean isPublicSample() { return publicSample; }
    public void setPublicSample(boolean publicSample) { this.publicSample = publicSample; }
    public ParseStatus getParseStatus() { return parseStatus; }
    public void setParseStatus(ParseStatus parseStatus) { this.parseStatus = parseStatus; }
    public String getParseError() { return parseError; }
    public void setParseError(String parseError) { this.parseError = parseError; }
    public long getUploaderId() { return uploaderId; }
    public long getCreatedAt() { return createdAt; }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("title", title);
        m.put("author", author);
        m.put("format", format.name());
        m.put("fileHash", fileHash);
        m.put("fileSize", fileSize);
        m.put("objectKey", objectKey);
        m.put("coverUrl", coverUrl);
        m.put("totalWords", totalWords);
        m.put("totalChapters", totalChapters);
        m.put("isPublicSample", publicSample);
        m.put("parseStatus", parseStatus.name());
        m.put("parseError", parseError);
        return m;
    }
}
