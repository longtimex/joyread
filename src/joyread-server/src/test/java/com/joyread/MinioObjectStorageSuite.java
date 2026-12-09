package com.joyread;

import com.joyread.store.JoyReadConfig;
import com.joyread.store.minio.MinioObjectStorage;
import io.minio.MinioClient;
import io.minio.RemoveObjectArgs;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.UUID;

import static com.joyread.TestRunner.assertEquals;
import static com.joyread.TestRunner.assertTrue;

/**
 * 真实 MinIO 冒烟（P6）。
 *
 * <p>本机没有 Docker/MinIO，默认跳过；在有 MinIO 的环境执行：</p>
 * <pre>
 *   export JOYREAD_TEST_MINIO_ENDPOINT=http://127.0.0.1:9000
 *   export JOYREAD_TEST_MINIO_USER=joyread_admin
 *   export JOYREAD_TEST_MINIO_PASSWORD=***
 *   export JOYREAD_TEST_MINIO_BUCKET=joyread-private
 *   java -cp ... com.joyread.MinioObjectStorageSuite
 * </pre>
 */
public final class MinioObjectStorageSuite {

    public static void main(String[] args) {
        String endpoint = System.getenv("JOYREAD_TEST_MINIO_ENDPOINT");
        if (endpoint == null || endpoint.isBlank()) {
            System.out.println("\n[SKIP] 未设置 JOYREAD_TEST_MINIO_ENDPOINT，跳过真实 MinIO 验证。");
            System.out.println("       本机无 Docker 时，P6 的等价验证见 JdbcContractSuite RC-19（内存 ObjectStorage）。");
            return;
        }
        TestRunner r = new TestRunner();
        System.out.println("\n================ [7] MinIO 真实环境冒烟 ================");
        r.run("MINIO", "MO-01", "私有桶自动创建、写入/回读/存在性判断与预签名 PUT", () -> {
            String user = env("JOYREAD_TEST_MINIO_USER", "joyread_admin");
            String password = env("JOYREAD_TEST_MINIO_PASSWORD", "");
            String bucket = env("JOYREAD_TEST_MINIO_BUCKET", "joyread-private");
            JoyReadConfig cfg = JoyReadConfig.jdbc("jdbc:h2:mem:minio;MODE=MySQL", "sa", "")
                    .withMinio(endpoint, user, password, bucket);
            MinioObjectStorage storage = MinioObjectStorage.connect(cfg);

            String key = "test/" + UUID.randomUUID() + ".txt";
            byte[] payload = "悦读云 MinIO 冒烟正文".getBytes(StandardCharsets.UTF_8);
            storage.put(key, payload, "text/plain; charset=utf-8");
            assertTrue(storage.exists(key), "写入后应存在");
            assertEquals(sha256(payload), sha256(storage.get(key)), "回读内容应一致");

            String url = storage.presignedPutUrl(key, Duration.ofMinutes(10));
            assertTrue(url.contains(bucket) && url.contains("X-Amz-Signature"), "预签名 URL 应包含桶名与签名");

            MinioClient client = MinioClient.builder().endpoint(endpoint).credentials(user, password).build();
            try {
                client.removeObject(RemoveObjectArgs.builder().bucket(bucket).object(key).build());
            } catch (Exception e) {
                throw new IllegalStateException("清理测试对象失败: " + e.getMessage(), e);
            }
            assertTrue(!storage.exists(key), "删除后应不存在");
        });
        System.exit(r.summaryAndExitCode());
    }

    private static String env(String key, String def) {
        String v = System.getenv(key);
        return v == null || v.isBlank() ? def : v;
    }

    private static String sha256(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
