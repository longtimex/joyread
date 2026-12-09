package com.joyread.android.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 本地离线图书元数据表（对应 SDS 5.2 Room 实体 1，扩展阅读状态、置顶、评分、回收站与最后阅读时间）
 * 注意：下载安装后的初始冷启动公版书默认 readStatus="WANT", lastReadAt=0L，无任何虚构阅读记录。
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
    val updatedAt: Long = System.currentTimeMillis(),
    val totalChapters: Int = 1,
    val readStatus: String = "WANT", // WANT / READING / FINISHED / ARCHIVED
    val pinned: Boolean = false,
    val rating: Int = 0, // 0 表示未评分，1~5 星
    val shortReview: String = "",
    val deleted: Boolean = false,
    val deletedAt: Long = 0L,
    val lastReadAt: Long = 0L,
    val isPublicSample: Boolean = false,
    val sourceUrl: String? = null,
    /**
     * 服务端分配的书 ID（BUG-26）。
     * 本地导入的书用时间戳当主键，上传成功后服务端会分配自己的 ID；
     * 推送进度/批注必须带上云端 ID，否则数据会写进一本「不存在的书」。
     * 0 表示尚未上传成功，此时进度与批注先留在本地队列，等上传完成后再推。
     */
    val remoteBookId: Long = 0L
)

/**
 * 本地离线章节内容与摘要表（支撑 EPUB/TXT/剪藏离线秒开、书内全文检索、AI 语境切片与 72h 前情回顾）
 */
@Entity(
    tableName = "local_book_chapter",
    primaryKeys = ["bookId", "chapterIndex"],
    indices = [Index(value = ["bookId"])]
)
data class LocalBookChapterEntity(
    val bookId: Long,
    val chapterIndex: Int,
    val title: String,
    val startLocator: String,
    val htmlContent: String,
    val plainText: String,
    val summaryText: String = "",
    val wordCount: Int = 0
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
    val dirty: Boolean = true,
    val currentChapterIndex: Int = 1,
    val remoteDevicePlatform: String = "ANDROID"
)

/**
 * 本地划线与批注表（对应 SDS 5.2 Room 实体 3，支持 4 色高亮、#标签、[[双链]] 与冲突备份 JSON）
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
    val updatedAt: Long = System.currentTimeMillis(),
    val chapterIndex: Int = 1,
    val conflictBackupJson: String? = null
)

/**
 * 本地书签表（对应 FR-03 书签锚点快速添加与跳转）
 */
@Entity(
    tableName = "local_bookmark",
    indices = [Index(value = ["bookId"])]
)
data class LocalBookmarkEntity(
    @PrimaryKey(autoGenerate = true) val bookmarkId: Long = 0L,
    val bookId: Long,
    val chapterIndex: Int,
    val locator: String,
    val label: String,
    val snippet: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

/**
 * 本地 SM-2 记忆复习卡片表（对应 SDS 5.2 Room 实体 4，支持 QA 问答卡与 CLOZE {{挖空}}卡）
 * 初始标准规律状态：easinessFactor=2.5, intervalDays=0, repetitions=0, status="NEW"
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
    val nextReviewAt: Long = System.currentTimeMillis(),
    val bookId: Long = 0L,
    val cardType: String = "QA", // QA / CLOZE
    val status: String = "NEW", // NEW / LEARNING / REVIEW
    val remoteUuid: String? = null,
    val lastReviewedDate: String = ""
)

/**
 * 本地闪卡复习历史表（用于真实计算 SM-2 记忆保持率与每日新学上限 BR-17）
 */
@Entity(
    tableName = "local_review_log",
    indices = [Index(value = ["reviewDate"])]
)
data class LocalReviewLogEntity(
    @PrimaryKey(autoGenerate = true) val logId: Long = 0L,
    val cardId: Long,
    val rating: Int, // 1..4
    val wasNewCard: Boolean,
    val prevIntervalDays: Int,
    val newIntervalDays: Int,
    val reviewDate: String, // YYYY-MM-DD
    val reviewedAt: Long = System.currentTimeMillis()
)

/**
 * 本地每日阅读统计表（用于真实记录每日阅读秒数、字数、打卡达标、冰冻卡抵扣与热力图，下载初始无虚假历史记录）
 */
@Entity(tableName = "local_daily_stat")
data class LocalDailyStatEntity(
    @PrimaryKey val date: String, // YYYY-MM-DD
    val durationSeconds: Int = 0,
    val wordsRead: Int = 0,
    val cardsReviewed: Int = 0,
    val pomodoroCount: Int = 0,
    val goalAchieved: Boolean = false,
    val usedStreakFreeze: Boolean = false
)

/**
 * 本地阅读成就勋章表（下载初始 unlocked=false，随真实阅读行为解锁）
 */
@Entity(tableName = "local_badge")
data class LocalBadgeEntity(
    @PrimaryKey val badgeCode: String,
    val badgeName: String,
    val description: String,
    val unlocked: Boolean = false,
    val unlockedAt: Long = 0L
)

/**
 * 本地防剧透共读小组表（对应 FR-06）
 */
@Entity(tableName = "local_club")
data class LocalClubEntity(
    @PrimaryKey val clubId: Long,
    val bookId: Long,
    val bookTitle: String,
    val name: String,
    val description: String,
    val inviteCode: String,
    val spoilerGuardEnabled: Boolean = true,
    val memberCount: Int = 1,
    val joined: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
)

/**
 * 本地共读圈书友想法表（每条想法绑定 unlockChapterIndex 与 unlockProgressPct，按当前真实阅读进度动态防剧透）
 */
@Entity(
    tableName = "local_club_post",
    indices = [Index(value = ["clubId"])]
)
data class LocalClubPostEntity(
    @PrimaryKey(autoGenerate = true) val postId: Long = 0L,
    val clubId: Long,
    val bookId: Long,
    val bookTitle: String,
    val authorName: String,
    val unlockChapterIndex: Int,
    val unlockProgressPct: Double,
    val quoteText: String = "",
    val content: String,
    val isSelfPost: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    /**
     * BUG-39：投递状态。
     * PENDING=发送中，SENT=已同步，FAILED=发送失败（界面上给「重试」入口）。
     * 以前发帖失败时异常被吞掉，帖子只存在本机，其他书友永远看不到。
     */
    val deliveryStatus: String = "SENT"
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
