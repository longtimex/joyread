package com.joyread.store;

import com.joyread.module.book.Book;

import java.util.List;
import java.util.Optional;

/**
 * 电子书元数据仓储（对应 book 表）。
 */
public interface BookRepository {
    Optional<Book> findById(long id);

    Optional<Book> findByFileHash(String fileHash);

    void insert(Book book);

    void update(Book book);

    List<Book> findAll();

    /** 公版试读书且解析完成，用于新用户冷启动自动上书架。 */
    List<Book> findReadyPublicSamples();

    /**
     * 原子地把解析状态从 UPLOADING 推进到 PARSING，替代原先的 synchronized(book) 检查。
     * @return 状态允许推进并已更新时 true
     */
    boolean markParsingIfUploading(long bookId);
}
