package com.joyread.store;

import com.joyread.module.reader.Annotation;

import java.util.List;
import java.util.Optional;

/**
 * 划线/批注仓储（对应 annotation 表，uuid 全局唯一）。
 */
public interface AnnotationRepository {
    Optional<Annotation> findByUuid(String uuid);

    void upsert(Annotation annotation);

    /** @param bookIdFilter 为 null 时返回该用户全部书目的批注 */
    List<Annotation> listByUser(long userId, Long bookIdFilter, boolean includeDeleted);

    List<Annotation> listByUserSince(long userId, long cursor);
}
