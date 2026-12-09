package com.joyread.store.minio;

import com.joyread.common.BizException;
import com.joyread.common.ErrorCode;
import com.joyread.store.JoyReadConfig;
import com.joyread.store.ObjectStorage;
import io.minio.BucketExistsArgs;
import io.minio.GetObjectArgs;
import io.minio.GetPresignedObjectUrlArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.StatObjectArgs;
import io.minio.errors.ErrorResponseException;
import io.minio.http.Method;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.time.Duration;

/**
 * MinIO 私有桶实现（对应方案 P6）：书籍原文件按 {@code book.object_key} 存放，
 * 预签名 PUT 供客户端直传，服务端在解析完成后回读校验与重解析。
 */
public final class MinioObjectStorage implements ObjectStorage {

    private final MinioClient client;
    private final String bucket;

    private MinioObjectStorage(MinioClient client, String bucket) {
        this.client = client;
        this.bucket = bucket;
    }

    /** 建连并确保桶存在；任何失败都抛出，由装配层按环境决定回退或终止。 */
    public static MinioObjectStorage connect(JoyReadConfig config) {
        MinioClient client = MinioClient.builder()
                .endpoint(config.minioEndpoint())
                .credentials(config.minioUser(), config.minioPassword())
                .build();
        String bucket = config.minioBucket();
        try {
            boolean exists = client.bucketExists(BucketExistsArgs.builder().bucket(bucket).build());
            if (!exists) {
                client.makeBucket(MakeBucketArgs.builder().bucket(bucket).build());
            }
        } catch (Exception e) {
            throw new IllegalStateException("MinIO 连接失败（" + config.minioEndpoint() + " / " + bucket + "）: "
                    + e.getMessage(), e);
        }
        System.out.println("[joyread] 对象存储：MinIO（" + config.minioEndpoint() + " / " + bucket + "）");
        return new MinioObjectStorage(client, bucket);
    }

    @Override
    public void put(String objectKey, byte[] data, String contentType) {
        try (ByteArrayInputStream in = new ByteArrayInputStream(data)) {
            client.putObject(PutObjectArgs.builder()
                    .bucket(bucket)
                    .object(objectKey)
                    .stream(in, data.length, -1)
                    .contentType(contentType == null ? "application/octet-stream" : contentType)
                    .build());
        } catch (Exception e) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "对象存储写入失败: " + e.getMessage());
        }
    }

    @Override
    public byte[] get(String objectKey) {
        try (InputStream in = client.getObject(GetObjectArgs.builder()
                .bucket(bucket).object(objectKey).build())) {
            return in.readAllBytes();
        } catch (ErrorResponseException e) {
            if ("NoSuchKey".equals(e.errorResponse().code())) {
                throw new BizException(ErrorCode.ENTITY_NOT_FOUND, "对象不存在: " + objectKey);
            }
            throw new BizException(ErrorCode.INTERNAL_ERROR, "对象存储读取失败: " + e.getMessage());
        } catch (Exception e) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "对象存储读取失败: " + e.getMessage());
        }
    }

    @Override
    public boolean exists(String objectKey) {
        try {
            client.statObject(StatObjectArgs.builder().bucket(bucket).object(objectKey).build());
            return true;
        } catch (ErrorResponseException e) {
            return false;
        } catch (Exception e) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "对象存储状态查询失败: " + e.getMessage());
        }
    }

    @Override
    public String presignedPutUrl(String objectKey, Duration ttl) {
        try {
            return client.getPresignedObjectUrl(GetPresignedObjectUrlArgs.builder()
                    .method(Method.PUT)
                    .bucket(bucket)
                    .object(objectKey)
                    .expiry((int) Math.max(60L, ttl.toSeconds()))
                    .build());
        } catch (Exception e) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "预签名地址生成失败: " + e.getMessage());
        }
    }

    @Override
    public String backend() {
        return "minio";
    }
}
