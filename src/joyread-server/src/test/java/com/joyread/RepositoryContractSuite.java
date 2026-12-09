package com.joyread;

import com.joyread.store.Repositories;

/**
 * 仓储契约测试（内存实现）：RC-01 ~ RC-12。
 * 用例本体在 {@link RepositoryContractCases}，JDBC 实现复用同一套。
 */
public final class RepositoryContractSuite {

    public static void main(String[] args) {
        TestRunner r = new TestRunner();
        System.out.println("\n================ [4] 仓储契约测试 · InMemory ================");
        RepositoryContractCases.register(r, Repositories::inMemory);
        System.exit(r.summaryAndExitCode());
    }
}
