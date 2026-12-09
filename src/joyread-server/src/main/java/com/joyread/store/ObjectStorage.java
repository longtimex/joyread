package com.joyread.store;

import java.time.Duration;

/**
 * 书籍原文件对象存储（对应《持久化改造方案》P6：MinIO 私有桶）。
 *
 * <p>内存实现用于开发/自动化测试；生产实现为 MinIO，对象 Key 保存在 {@code book.object_key}。</p>
 */
public interface ObjectStorage {

    void put(String objectKey, byte[] data, String contentType);

    byte[] get(String objectKey);

    boolean exists(String objectKey);

    /**
     * 直传用的预签名 PUT 地址；内存实现返回 {@code memory://} 占位，表示需走服务端中转上传。
     */
    String presignedPutUrl(String objectKey, Duration ttl);

    String backend();
}
