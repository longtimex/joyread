package com.joyread;

import com.joyread.store.ObjectStorage;
import com.joyread.store.Repositories;
import com.joyread.store.jdbc.Db;
import com.joyread.store.jdbc.JdbcStores;
import com.joyread.store.memory.MemoryStores;
import com.joyread.store.redis.RedisStores;
import com.github.fppt.jedismock.RedisServer;
import org.h2.tools.RunScript;

import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.util.UUID;

/**
 * 冒烟套件的本地自检：不依赖 Docker，用 H2（文件级共享内存库）+ jedis-mock + 内存对象存储
 * 跑完 phase1 → phase2 的完整断言链。
 *
 * <p>目的：在提交 CI 之前先证明「冒烟套件本身的逻辑与状态文件」是正确的；
 * 真实 MySQL/Redis/MinIO 的验证仍由 GitHub Actions 执行。</p>
 */
public final class SmokeLogicSuite {

    public static void main(String[] args) {
        TestRunner r = new TestRunner();
        System.out.println("\n================ [9] 冒烟套件本地自检（H2 + jedis-mock） ================");

        // 两阶段共享同一签名密钥（真实 CI 由 JOYREAD_JWT_SECRET 提供）
        System.setProperty("joyread.jwt.secret", "smoke-local-jwt-secret-0123456789abcdef0123456789abcdef");

        String url = "jdbc:h2:mem:smoke_logic_" + UUID.randomUUID().toString().replace("-", "")
                + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1";
        Path stateFile = Path.of("target", "smoke-logic-state.txt");

        RedisServer server = null;
        RedisStores redis = null;
        try {
            Files.deleteIfExists(stateFile);
            server = RedisServer.newRedisServer().start();
            redis = RedisStores.connect(com.joyread.store.JoyReadConfig
                    .jdbc("jdbc:h2:mem:unused;MODE=MySQL", "sa", "")
                    .withRedis(server.getHost(), server.getBindPort(), ""));
            ObjectStorage storage = MemoryStores.objectStorage();

            Db db1 = new Db(url, "sa", "");
            initSchema(db1);
            Repositories phase1Repo = JdbcStores.assemble(db1, redis, storage);
            PersistenceSmokeSuite.runPhase1(r, stateFile, phase1Repo);

            // 新连接池 + 新仓储实例 = 模拟“进程重新装配”，DB/Redis/对象存储保持同一份
            Db db2 = new Db(url, "sa", "");
            Repositories phase2Repo = JdbcStores.assemble(db2, redis, storage);
            PersistenceSmokeSuite.runPhase2(r, stateFile, phase2Repo);

            r.run("SMOKE-LOCAL", "SL-01", "状态文件已生成并含关键字段", () -> {
                String raw;
                try {
                    raw = Files.readString(stateFile, StandardCharsets.UTF_8);
                } catch (java.io.IOException e) {
                    throw new IllegalStateException("读取状态文件失败", e);
                }
                var state = com.joyread.common.JsonUtil.parseObject(raw);
                com.joyread.TestRunner.assertTrue(
                        com.joyread.common.JsonUtil.longVal(state, "uid", 0L) > 0, "state 应含 uid");
                com.joyread.TestRunner.assertTrue(
                        !com.joyread.common.JsonUtil.str(state, "tokenA", "").isBlank(), "state 应含 tokenA");
            });
        } catch (Exception e) {
            e.printStackTrace();
            r.run("SMOKE-LOCAL", "SL-00", "自检环境初始化", () -> {
                throw new IllegalStateException(e);
            });
        } finally {
            if (redis != null) {
                redis.close();
            }
            if (server != null) {
                try {
                    server.stop();
                } catch (Exception ignored) {
                }
            }
        }
        System.exit(r.summaryAndExitCode());
    }

    private static void initSchema(Db db) {
        try (Connection conn = db.borrow();
             Reader reader = new InputStreamReader(
                     SmokeLogicSuite.class.getResourceAsStream("/h2-schema.sql"), StandardCharsets.UTF_8)) {
            RunScript.execute(conn, reader);
        } catch (Exception e) {
            throw new IllegalStateException("H2 schema 初始化失败: " + e.getMessage(), e);
        }
    }
}
