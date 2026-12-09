package com.joyread.store;

import java.util.Locale;
import java.util.Map;

/**
 * 服务端运行配置（对齐《持久化改造方案》第 2、6 节）。
 *
 * <p>全部来源于环境变量，避免把连接串与口令写进代码：</p>
 * <ul>
 *   <li>{@code JOYREAD_STORAGE}：{@code memory}（默认，开发与测试）/ {@code jdbc}（生产）</li>
 *   <li>{@code JOYREAD_DB_URL / JOYREAD_DB_USER / JOYREAD_DB_PASSWORD}：MySQL 连接</li>
 *   <li>{@code JOYREAD_REDIS_HOST / PORT / PASSWORD}：Redis 连接</li>
 *   <li>{@code JOYREAD_MINIO_ENDPOINT / USER / PASSWORD}：对象存储</li>
 * </ul>
 */
public final class JoyReadConfig {

    public enum StorageMode { MEMORY, JDBC }

    private final StorageMode storageMode;
    private final String dbUrl;
    private final String dbUser;
    private final String dbPassword;
    private final String redisHost;
    private final int redisPort;
    private final String redisPassword;
    private final String minioEndpoint;
    private final String minioUser;
    private final String minioPassword;
    private final String minioBucket;
    private final String profile;

    private JoyReadConfig(StorageMode storageMode, String dbUrl, String dbUser, String dbPassword,
                          String redisHost, int redisPort, String redisPassword,
                          String minioEndpoint, String minioUser, String minioPassword,
                          String minioBucket, String profile) {
        this.storageMode = storageMode;
        this.dbUrl = dbUrl;
        this.dbUser = dbUser;
        this.dbPassword = dbPassword;
        this.redisHost = redisHost;
        this.redisPort = redisPort;
        this.redisPassword = redisPassword;
        this.minioEndpoint = minioEndpoint;
        this.minioUser = minioUser;
        this.minioPassword = minioPassword;
        this.minioBucket = minioBucket;
        this.profile = profile;
    }

    /** 测试与嵌入式场景：直接指定 JDBC 连接，等价于 JOYREAD_STORAGE=jdbc。 */
    public static JoyReadConfig jdbc(String url, String user, String password) {
        return new JoyReadConfig(StorageMode.JDBC, url, user, password,
                "localhost", 6379, "", "http://localhost:9000", "joyread_admin", "", "joyread-private", "test");
    }

    public static JoyReadConfig fromEnv() {
        return fromEnv(System.getenv());
    }

    static JoyReadConfig fromEnv(Map<String, String> env) {
        String rawMode = str(env, "JOYREAD_STORAGE", "memory").toLowerCase(Locale.ROOT);
        StorageMode mode;
        switch (rawMode) {
            case "jdbc", "mysql" -> mode = StorageMode.JDBC;
            case "memory", "mem", "" -> mode = StorageMode.MEMORY;
            default -> throw new IllegalStateException(
                    "JOYREAD_STORAGE 仅支持 memory / jdbc，当前取值: " + rawMode);
        }
        if (mode == StorageMode.JDBC) {
            requireEnv(env, "JOYREAD_DB_URL", "MySQL 连接串（如 jdbc:mysql://mysql:3306/joyread?...&serverTimezone=UTC）");
            requireEnv(env, "JOYREAD_DB_USER", "MySQL 用户名");
        }
        return new JoyReadConfig(
                mode,
                str(env, "JOYREAD_DB_URL", "jdbc:mysql://localhost:3306/joyread?useUnicode=true&characterEncoding=utf8&serverTimezone=UTC"),
                str(env, "JOYREAD_DB_USER", "root"),
                str(env, "JOYREAD_DB_PASSWORD", ""),
                str(env, "JOYREAD_REDIS_HOST", "localhost"),
                intVal(env, "JOYREAD_REDIS_PORT", 6379),
                str(env, "JOYREAD_REDIS_PASSWORD", ""),
                str(env, "JOYREAD_MINIO_ENDPOINT", "http://localhost:9000"),
                str(env, "JOYREAD_MINIO_USER", "joyread_admin"),
                str(env, "JOYREAD_MINIO_PASSWORD", ""),
                str(env, "JOYREAD_MINIO_BUCKET", "joyread-private"),
                str(env, "SPRING_PROFILES_ACTIVE", "dev")
        );
    }

    /** 测试/组合装配：在现有配置上覆盖 Redis 地址。 */
    public JoyReadConfig withRedis(String host, int port, String password) {
        return new JoyReadConfig(storageMode, dbUrl, dbUser, dbPassword,
                host, port, password, minioEndpoint, minioUser, minioPassword, minioBucket, profile);
    }

    /** 测试/组合装配：在现有配置上覆盖 MinIO 参数。 */
    public JoyReadConfig withMinio(String endpoint, String user, String password, String bucket) {
        return new JoyReadConfig(storageMode, dbUrl, dbUser, dbPassword,
                redisHost, redisPort, redisPassword, endpoint, user, password, bucket, profile);
    }

    public StorageMode storageMode() { return storageMode; }
    public boolean isJdbc() { return storageMode == StorageMode.JDBC; }
    public String dbUrl() { return dbUrl; }
    public String dbUser() { return dbUser; }
    public String dbPassword() { return dbPassword; }
    public String redisHost() { return redisHost; }
    public int redisPort() { return redisPort; }
    public String redisPassword() { return redisPassword; }
    public String minioEndpoint() { return minioEndpoint; }
    public String minioUser() { return minioUser; }
    public String minioPassword() { return minioPassword; }
    public String minioBucket() { return minioBucket; }
    public String profile() { return profile; }

    /**
     * 生产环境保护：prod profile 下不允许落到内存实现，避免容器重启即丢数据。
     * P2 阶段 JDBC 实现接入后由 {@code Repositories.create} 调用。
     */
    public void assertNotMemoryInProduction() {
        if ("prod".equalsIgnoreCase(profile) && storageMode == StorageMode.MEMORY) {
            throw new IllegalStateException(
                    "生产 profile 下必须设置 JOYREAD_STORAGE=jdbc，拒绝以内存存储启动（重启将丢失全部业务数据）");
        }
    }

    /** JOYREAD_STORAGE=jdbc 时，连接信息必须显式给出，避免静默连到 localhost 的“假成功”。 */
    private static void requireEnv(Map<String, String> env, String key, String meaning) {
        String value = env.get(key);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("存储后端为 jdbc 时必须设置 " + key + "（" + meaning + "）");
        }
    }

    private static String str(Map<String, String> env, String key, String def) {
        String v = env.get(key);
        return (v == null || v.isBlank()) ? def : v.trim();
    }

    private static int intVal(Map<String, String> env, String key, int def) {
        try {
            String v = env.get(key);
            return (v == null || v.isBlank()) ? def : Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }
}
