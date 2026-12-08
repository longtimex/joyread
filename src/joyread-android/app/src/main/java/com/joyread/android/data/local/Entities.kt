package com.joyread.android.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 本地离线图书元数据表（对应 SDS 5.2 Room 实体 1）
 */
@Entity(
    tableName = "local_book",
    indices = [Index(value = ["fileSha256"])]
)
data class LocalBookEntity(
    @PrimaryKey val bookId: Long,
    val title: String,
    val author: String,
    val format: String, // EPUB / PDF / TXT
    val fileSha256: String,
    val totalWords: Int,
    val localFilePath: String?,
    val shelfGroup: String = "默认书架",
    val cachedOffline: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * 本地阅读进度表（Single Source of Truth，对应 SDS 5.2 Room 实体 2）
 */
@Entity(tableName = "local_progress")
data class LocalProgressEntity(
    @PrimaryKey val bookId: Long,
    val locator: String,
    val progressPct: Double,
    val chapterTitle: String,
    val version: Long,
    val clientUpdatedAt: Long,
    val lastSyncedAt: Long = 0L,
    val dirty: Boolean = true
)

/**
 * 本地划线与批注表（对应 SDS 5.2 Room 实体 3）
 */
@Entity(
    tableName = "local_annotation",
    indices = [Index(value = ["bookId", "deleted"])]
)
data class LocalAnnotationEntity(
    @PrimaryKey val annotationUuid: String,
    val bookId: Long,
    val startLocator: String,
    val endLocator: String,
    val quoteText: String,
    val noteContent: String,
    val color: String = "#FDE047",
    val tagsJson: String = "[]",
    val version: Long = 1L,
    val deleted: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * 本地 SM-2 记忆复习卡片表（对应 SDS 5.2 Room 实体 4）
 */
@Entity(
    tableName = "local_review_card",
    indices = [Index(value = ["nextReviewAt"])]
)
data class LocalReviewCardEntity(
    @PrimaryKey val cardId: Long,
    val annotationUuid: String,
    val bookTitle: String,
    val frontPrompt: String,
    val backAnswer: String,
    val easinessFactor: Double = 2.5,
    val intervalDays: Int = 0,
    val repetitions: Int = 0,
    val nextReviewAt: Long = System.currentTimeMillis()
)

/**
 * 增量同步水位线元数据表（对应 SDS 5.2 Room 实体 5）
 */
@Entity(tableName = "sync_meta")
data class SyncMetaEntity(
    @PrimaryKey val userId: Long,
    val lastServerVersion: Long = 0L,
    val deviceId: String,
    val lastSyncTimestamp: Long = 0L
)

/**
 * 离线待同步操作队列（幂等 clientRequestId + 指数退避补偿，对应 SDS 5.2 Room 实体 6）
 */
@Entity(
    tableName = "sync_pending_queue",
    indices = [Index(value = ["status", "createdAt"])]
)
data class SyncPendingQueueEntity(
    @PrimaryKey val clientRequestId: String,
    val entityType: String, // PROGRESS / ANNOTATION / REVIEW / HEARTBEAT
    val entityKey: String,
    val payloadJson: String,
    val status: String = "PENDING", // PENDING / SYNCING / DONE / FAILED
    val retryCount: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)
