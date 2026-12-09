package com.joyread.store;

import com.joyread.module.auth.User;

import java.util.List;
import java.util.Optional;

/**
 * 用户账号仓储（对应 sys_user 表）。
 * 内存实现返回「活对象」，JDBC 实现返回行快照，因此调用方修改字段后必须显式调用 {@link #update(User)}。
 */
public interface UserRepository {
    Optional<User> findById(long id);

    Optional<User> findByEmail(String emailLower);

    boolean existsByEmail(String emailLower);

    /** 插入用户，邮箱冲突时返回 false（不抛异常，由服务层决定错误码）。 */
    boolean insert(User user);

    void update(User user);

    List<User> findAll();

    long count();

    /**
     * 事务内锁住用户行（JDBC 为 {@code SELECT ... FOR UPDATE}），
     * 用于多实例下串行化「设备数量上限 / 存储配额」等用户级检查。
     */
    void lockForUpdate(long userId);
}
