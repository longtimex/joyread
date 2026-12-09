package com.joyread.store;

import java.util.function.Supplier;

/**
 * 事务模板抽象：JDBC 后端绑定数据库事务（{@code Db.inTx}），内存后端为直通执行。
 * 服务层只依赖该接口，切换持久化后端时不需要感知连接与回滚细节。
 */
public interface Transactions {

    <T> T inTx(Supplier<T> work);

    /** 内存实现：无事务语义，直接执行。 */
    Transactions NONE = new Transactions() {
        @Override
        public <T> T inTx(Supplier<T> work) {
            return work.get();
        }
    };
}
