package com.joyread.android.data.repository

import com.google.gson.Gson
import com.joyread.android.data.local.AnnotationDao
import com.joyread.android.data.local.BookDao
import com.joyread.android.data.local.LocalAnnotationEntity
import com.joyread.android.data.local.LocalProgressEntity
import com.joyread.android.data.local.ProgressDao
import com.joyread.android.data.local.SyncMetaEntity
import com.joyread.android.data.local.SyncPendingQueueEntity
import com.joyread.android.data.local.SyncQueueDao
import com.joyread.android.data.remote.AnnotationChangePayload
import com.joyread.android.data.remote.JoyReadApi
import com.joyread.android.data.remote.ProgressUpdatePayload
import com.joyread.android.data.remote.SyncPushRequest
import kotlinx.coroutines.sync.Mutex
import retrofit2.HttpException
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

/**
 * 一次队列冲刷的结果。
 *
 * 之所以不只返回「成功条数」，是因为调用方需要区分三种情况来决定怎么重试：
 * - 网络/服务端 5xx：稍后再试，**不计入**失败次数；
 * - 401：令牌过期，交给 Authenticator 刷新，**不计入**失败次数；
 * - 4xx 业务错误：服务端明确拒绝，累计次数，超限标 DEAD 并在界面提示。
 */
data class FlushResult(
    val pushed: Int = 0,
    val remaining: Int = 0,
    val authExpired: Boolean = false,
    val networkError: Boolean = false,
    val rejected: Int = 0
)

/** 单条队列记录的处理结论。 */
private enum class ItemOutcome { DONE, RETRY_LATER, AUTH_EXPIRED, REJECTED }

/**
 * 离线优先数据仓库（Offline-First Single Source of Truth）
 * 1. 所有翻页与批注写入优先落盘 Room 本地库，保障无网秒开、零阻塞；
 * 2. 同步将变更封包写入 sync_pending_queue（携带 UUID clientRequestId）；
 * 3. 网络恢复后由 SyncWorker 顺序冲刷并按服务端最新 cursor 执行增量拉取与 LWW 合并。
 */
@Singleton
class OfflineFirstRepository @Inject constructor(
    private val progressDao: ProgressDao,
    private val annotationDao: AnnotationDao,
    private val syncQueueDao: SyncQueueDao,
    private val bookDao: BookDao,
    private val api: JoyReadApi,
    private val bookOps: RemoteBookOps,
    private val reviewOps: RemoteReviewOps,
    @Named("deviceId") private val deviceId: String
) {
    private val gson = Gson()

    /**
     * 进度写入互斥锁。
     *
     * saveProgressOffline 是「读 version → +1 → 写回」的复合操作，
     * 并发调用（翻页节流边界、切书、同步回写同时发生）会读到同一个旧 version，
     * 各自写回相同的 version+1，导致版本号不再单调递增。
     * 服务端 LWW 冲突判定完全依赖 version 大小，版本重复会判错哪边是最新进度，
     * 表现为「另一台设备上的进度覆盖了当前进度」。这里串行化写入。
     *
     * 注意：Mutex 不可重入，此处只包裹 saveProgressOffline 自身，
     * 不覆盖会再次进入本方法的调用链。
     */
    private val progressWriteMutex = Mutex()

    suspend fun saveProgressOffline(
        bookId: Long,
        locator: String,
        progressPct: Double,
        chapterTitle: String,
        nowMillis: Long = System.currentTimeMillis()
    ): SyncPendingQueueEntity {
        // 必须用 lock/unlock 而非 withLock：withLock 的 action 是非 suspend lambda，
        // 无法在其中调用 DAO 的挂起函数。try/finally 保证异常时也释放锁。
        progressWriteMutex.lock()
        try {
            val existing = progressDao.getProgress(bookId)
            val nextVersion = (existing?.version ?: 0L) + 1L
            val clampedPct = progressPct.coerceIn(0.0, 100.0)
            val entity = LocalProgressEntity(
                bookId = bookId,
                locator = locator,
                progressPct = clampedPct,
                chapterTitle = chapterTitle,
                version = nextVersion,
                clientUpdatedAt = nowMillis,
                lastSyncedAt = existing?.lastSyncedAt ?: 0L,
                dirty = true,
                currentChapterIndex = extractChapterIndex(locator),
                remoteDevicePlatform = "ANDROID"
            )
            progressDao.upsertProgress(entity)

            val requestId = UUID.randomUUID().toString()
            val payload = gson.toJson(
                mapOf(
                    "bookId" to bookId,
                    "locator" to locator,
                    "progressPercent" to clampedPct,
                    "clientUpdatedAt" to nowMillis
                )
            )
            // BUG-22：同一本书只保留最新一条待推送进度，避免离线翻页把队列撑爆
            syncQueueDao.supersedePendingProgress(bookId.toString())
            val queueItem = SyncPendingQueueEntity(
                clientRequestId = requestId,
                entityType = "PROGRESS",
                entityKey = bookId.toString(),
                payloadJson = payload,
                status = "PENDING",
                retryCount = 0,
                createdAt = nowMillis
            )
            syncQueueDao.enqueue(queueItem)
            return queueItem
        } finally {
            progressWriteMutex.unlock()
        }
    }

    suspend fun saveAnnotationOffline(annotation: LocalAnnotationEntity): SyncPendingQueueEntity =
        enqueueAnnotation(annotation)

    /**
     * BUG-03：删除批注必须走仓库写入，否则不会生成同步记录，
     * 手机上删掉的划线在 Web 端和其他设备上依然存在。
     *
     * 这里选择「先落本地、立刻入队」，而不是等 5 秒撤销倒计时结束再入队：
     * 用户在这 5 秒里杀掉进程时，删除动作不会丢。撤销会再产生一条
     * deleted=false 的记录，服务端按 clientUpdatedAt 取最新，最终状态仍然正确。
     */
    suspend fun softDeleteAnnotationOffline(uuid: String, nowMillis: Long = System.currentTimeMillis()): LocalAnnotationEntity? {
        val existing = annotationDao.getByUuid(uuid) ?: return null
        val deleted = existing.copy(deleted = true, updatedAt = nowMillis)
        enqueueAnnotation(deleted)
        return deleted
    }

    /** 撤销删除：把 deleted 置回 false 并入队，让其他端也恢复这条批注。 */
    suspend fun restoreAnnotationOffline(uuid: String, nowMillis: Long = System.currentTimeMillis()): LocalAnnotationEntity? {
        val existing = annotationDao.getByUuid(uuid) ?: return null
        val restored = existing.copy(deleted = false, updatedAt = nowMillis)
        enqueueAnnotation(restored)
        return restored
    }

    /**
     * BUG-08：移入回收站也走同步队列。
     * 原来云端删除挂在 5 秒撤销倒计时的协程里，一旦用户在这 5 秒里又删了别的书
     * （新横幅会 cancel 上一个倒计时）或者直接退出应用，这条云端删除就永远不会执行。
     */
    suspend fun queueBookDelete(bookId: Long, nowMillis: Long = System.currentTimeMillis()): SyncPendingQueueEntity =
        enqueueBookOp("BOOK_DELETE", bookId, nowMillis)

    /** 撤销删除：再排一条恢复记录，服务端按先后顺序执行，最终状态与本地一致。 */
    suspend fun queueBookRestore(bookId: Long, nowMillis: Long = System.currentTimeMillis()): SyncPendingQueueEntity =
        enqueueBookOp("BOOK_RESTORE", bookId, nowMillis)

    private suspend fun enqueueBookOp(
        type: String,
        bookId: Long,
        nowMillis: Long
    ): SyncPendingQueueEntity {
        val queueItem = SyncPendingQueueEntity(
            clientRequestId = UUID.randomUUID().toString(),
            entityType = type,
            entityKey = bookId.toString(),
            payloadJson = gson.toJson(mapOf("bookId" to bookId)),
            status = "PENDING",
            retryCount = 0,
            createdAt = nowMillis
        )
        syncQueueDao.enqueue(queueItem)
        return queueItem
    }

    /**
     * BUG-30：复习评分入队。
     * 卡片在服务端有 uuid 才能提交；没有 uuid 的卡（离线创建且还没同步）先跳过，
     * 等上传成功后再由下次复习补上。
     */
    suspend fun queueReviewSubmit(
        cardUuid: String,
        rating: Int,
        durationMs: Int = 4000,
        nowMillis: Long = System.currentTimeMillis()
    ): SyncPendingQueueEntity? {
        if (cardUuid.isBlank()) return null
        val queueItem = SyncPendingQueueEntity(
            clientRequestId = UUID.randomUUID().toString(),
            entityType = "REVIEW",
            entityKey = cardUuid,
            payloadJson = gson.toJson(ReviewSyncPayload(cardUuid, rating, durationMs)),
            status = "PENDING",
            retryCount = 0,
            createdAt = nowMillis
        )
        syncQueueDao.enqueue(queueItem)
        return queueItem
    }

    private suspend fun pushReviewItem(bearerToken: String, item: SyncPendingQueueEntity): ItemOutcome {
        val payload = try {
            gson.fromJson(item.payloadJson, ReviewSyncPayload::class.java)
        } catch (_: Exception) {
            null
        } ?: return ItemOutcome.REJECTED
        if (payload.uuid.isBlank()) return ItemOutcome.REJECTED
        val ok = reviewOps.submitReview(bearerToken, payload.uuid, payload.rating, payload.durationMs)
        return if (ok) ItemOutcome.DONE else ItemOutcome.REJECTED
    }

    private suspend fun enqueueAnnotation(annotation: LocalAnnotationEntity): SyncPendingQueueEntity {
        annotationDao.upsert(annotation)
        val queueItem = SyncPendingQueueEntity(
            clientRequestId = UUID.randomUUID().toString(),
            entityType = "ANNOTATION",
            entityKey = annotation.annotationUuid,
            payloadJson = gson.toJson(
                mapOf(
                    "uuid" to annotation.annotationUuid,
                    "bookId" to annotation.bookId
                )
            ),
            status = "PENDING",
            retryCount = 0,
            createdAt = annotation.updatedAt
        )
        syncQueueDao.enqueue(queueItem)
        return queueItem
    }

    /**
     * 顺序冲刷待同步队列。
     *
     * BUG-01：失败必须按类型区别对待 —— 服务器维护、断网、令牌过期都不该消耗重试次数，
     * 否则 WorkManager 重试几轮就会把这些改动永久放弃，界面还显示「0 条待同步」。
     * BUG-26：推送时必须使用服务端分配的书 ID，本地时间戳 ID 只在本地有效。
     */
    suspend fun flushPendingQueue(bearerToken: String): FlushResult {
        val pending = syncQueueDao.fetchPendingBatch(50)
        val doneIds = mutableListOf<String>()
        var rejected = 0
        var authExpired = false
        var networkError = false

        for (item in pending) {
            if (authExpired) break
            val outcome = try {
                when (item.entityType) {
                    "PROGRESS" -> pushProgressItem(bearerToken, item)
                    "ANNOTATION" -> pushAnnotationItem(bearerToken, item)
                    "BOOK_DELETE" -> pushBookOp(bearerToken, item, delete = true)
                    "BOOK_RESTORE" -> pushBookOp(bearerToken, item, delete = false)
                    "REVIEW" -> pushReviewItem(bearerToken, item)
                    else -> ItemOutcome.REJECTED // 未知类型没有重试价值
                }
            } catch (e: HttpException) {
                when {
                    e.code() == 401 -> {
                        authExpired = true
                        ItemOutcome.AUTH_EXPIRED
                    }
                    // 4xx 是服务端明确拒绝（参数非法、书不存在、越权等），重试没有意义
                    e.code() in 400..499 && e.code() != 408 && e.code() != 429 -> ItemOutcome.REJECTED
                    else -> {
                        networkError = true
                        ItemOutcome.RETRY_LATER
                    }
                }
            } catch (_: IOException) {
                // 断网、DNS 失败、连接超时：不消耗重试次数
                networkError = true
                ItemOutcome.RETRY_LATER
            } catch (_: Exception) {
                networkError = true
                ItemOutcome.RETRY_LATER
            }

            when (outcome) {
                ItemOutcome.DONE -> doneIds.add(item.clientRequestId)
                ItemOutcome.REJECTED -> {
                    rejected += 1
                    if (item.retryCount + 1 >= MAX_RETRIES) {
                        syncQueueDao.markDead(item.clientRequestId)
                    } else {
                        syncQueueDao.incrementRetry(item.clientRequestId)
                    }
                }
                ItemOutcome.AUTH_EXPIRED -> Unit
                ItemOutcome.RETRY_LATER -> Unit
            }
            if (networkError) break // 网络断了，后面的记录不用再试
        }

        if (doneIds.isNotEmpty()) {
            syncQueueDao.markDone(doneIds)
        }
        val remaining = syncQueueDao.countPending()
        return FlushResult(
            pushed = doneIds.size,
            remaining = remaining,
            authExpired = authExpired,
            networkError = networkError,
            rejected = rejected
        )
    }

    private suspend fun pushProgressItem(
        bearerToken: String,
        item: SyncPendingQueueEntity
    ): ItemOutcome {
        val localBookId = item.entityKey.toLongOrNull() ?: return ItemOutcome.REJECTED
        val local = progressDao.getProgress(localBookId) ?: return ItemOutcome.DONE // 书已被删除，记录作废
        val remoteBookId = resolveRemoteBookId(localBookId)
            ?: return ItemOutcome.RETRY_LATER // 书还没上传成功，等拿到云端 ID 再推

        val resp = api.pushSync(
            bearerToken = bearerToken,
            request = SyncPushRequest(
                clientRequestId = item.clientRequestId,
                deviceId = deviceId,
                progressUpdates = listOf(
                    ProgressUpdatePayload(
                        bookId = remoteBookId,
                        locator = local.locator,
                        progressPercent = local.progressPct,
                        currentChapterIndex = local.currentChapterIndex.coerceAtLeast(1),
                        devicePlatform = "ANDROID",
                        clientUpdatedAt = local.clientUpdatedAt
                    )
                )
            )
        )
        if (resp.code == 200 && resp.data != null) {
            progressDao.upsertProgress(
                local.copy(
                    version = maxOf(local.version, resp.data.newCursor),
                    lastSyncedAt = System.currentTimeMillis(),
                    dirty = false
                )
            )
            return ItemOutcome.DONE
        }
        return ItemOutcome.REJECTED
    }

    private suspend fun pushAnnotationItem(
        bearerToken: String,
        item: SyncPendingQueueEntity
    ): ItemOutcome {
        val local = annotationDao.getByUuid(item.entityKey) ?: return ItemOutcome.DONE
        val remoteBookId = resolveRemoteBookId(local.bookId)
            ?: return ItemOutcome.RETRY_LATER

        val resp = api.pushSync(
            bearerToken = bearerToken,
            request = SyncPushRequest(
                clientRequestId = item.clientRequestId,
                deviceId = deviceId,
                annotationChanges = listOf(
                    AnnotationChangePayload(
                        uuid = local.annotationUuid,
                        bookId = remoteBookId,
                        type = if (local.noteContent.isNotBlank()) "NOTE" else "HIGHLIGHT",
                        // BUG-19：章节号用实体里真实的值，划线范围用完整的起止定位符
                        chapterIndex = local.chapterIndex.coerceAtLeast(1),
                        locatorRange = if (local.endLocator.isNotBlank() && local.endLocator != local.startLocator) {
                            "${local.startLocator},${local.endLocator}"
                        } else {
                            local.startLocator
                        },
                        quoteText = local.quoteText,
                        noteContent = local.noteContent,
                        color = local.color,
                        deleted = local.deleted,
                        baseVersion = local.version,
                        clientUpdatedAt = local.updatedAt
                    )
                )
            )
        )
        if (resp.code == 200 && resp.data != null) {
            annotationDao.upsert(local.copy(version = maxOf(local.version, resp.data.newCursor)))
            return ItemOutcome.DONE
        }
        return ItemOutcome.REJECTED
    }

    /** 本地书 → 云端书 ID；0 表示尚未上传成功，返回 null 让调用方稍后再试。 */
    private suspend fun resolveRemoteBookId(localBookId: Long): Long? {
        val book = bookDao.getBookById(localBookId) ?: return null
        return book.remoteBookId.takeIf { it > 0L }
    }

    /**
     * 回收站操作。
     * 这本书如果从来没上传成功（没有云端 ID），服务端根本没有它，直接算完成。
     */
    private suspend fun pushBookOp(
        bearerToken: String,
        item: SyncPendingQueueEntity,
        delete: Boolean
    ): ItemOutcome {
        val localBookId = item.entityKey.toLongOrNull() ?: return ItemOutcome.REJECTED
        val remoteBookId = resolveRemoteBookId(localBookId) ?: return ItemOutcome.DONE
        val ok = if (delete) {
            bookOps.moveToRecycleBin(bearerToken, remoteBookId)
        } else {
            bookOps.restore(bearerToken, remoteBookId)
        }
        return if (ok) ItemOutcome.DONE else ItemOutcome.REJECTED
    }

    /**
     * 云端书 ID → 本地书。
     * 优先按 remoteBookId 匹配；公版试读书的本地 ID 与服务端 ID 一致，
     * 命中后顺手把映射补上，下次就直接走 remoteBookId（BUG-26）。
     */
    private suspend fun resolveLocalBookId(remoteBookId: Long): Long? {
        bookDao.getBookByRemoteId(remoteBookId)?.let { return it.bookId }
        val byLocalId = bookDao.getBookById(remoteBookId) ?: return null
        if (byLocalId.remoteBookId == 0L) {
            bookDao.upsertBook(byLocalId.copy(remoteBookId = remoteBookId))
        }
        return byLocalId.bookId
    }

    suspend fun pullRemoteDelta(bearerToken: String, userId: Long): Long {
        val meta = syncQueueDao.getSyncMeta(userId) ?: SyncMetaEntity(userId = userId, deviceId = deviceId)
        val resp = api.pullSync(bearerToken, meta.lastServerVersion)
        if (resp.code != 200) return meta.lastServerVersion
        val data = resp.data ?: return meta.lastServerVersion

        for (remote in data.progressUpdates) {
            val localBookId = resolveLocalBookId(remote.bookId) ?: continue
            val local = progressDao.getProgress(localBookId)
            if (local == null || remote.clientUpdatedAt >= local.clientUpdatedAt) {
                progressDao.upsertProgress(
                    LocalProgressEntity(
                        bookId = localBookId,
                        locator = remote.locator,
                        progressPct = remote.progressPercent.coerceIn(0.0, 100.0),
                        chapterTitle = local?.chapterTitle ?: "第 ${remote.currentChapterIndex} 章",
                        version = remote.syncVersion,
                        clientUpdatedAt = remote.clientUpdatedAt,
                        lastSyncedAt = System.currentTimeMillis(),
                        dirty = false,
                        currentChapterIndex = remote.currentChapterIndex.coerceAtLeast(1),
                        remoteDevicePlatform = remote.devicePlatform.ifBlank { "WEB" }
                    )
                )
            }
        }

        for (remoteAnno in data.annotations) {
            val localBookId = resolveLocalBookId(remoteAnno.bookId) ?: continue
            val local = annotationDao.getByUuid(remoteAnno.uuid)
            if (local == null || remoteAnno.clientUpdatedAt >= local.updatedAt) {
                val (startLocator, endLocator) = splitLocatorRange(remoteAnno.locatorRange)
                annotationDao.upsert(
                    LocalAnnotationEntity(
                        annotationUuid = remoteAnno.uuid,
                        bookId = localBookId,
                        startLocator = startLocator,
                        endLocator = endLocator,
                        quoteText = remoteAnno.quoteText,
                        noteContent = remoteAnno.noteContent,
                        color = remoteAnno.color,
                        version = remoteAnno.syncVersion,
                        deleted = remoteAnno.deleted,
                        updatedAt = remoteAnno.clientUpdatedAt,
                        chapterIndex = remoteAnno.chapterIndex.coerceAtLeast(1)
                    )
                )
            }
        }

        val updatedMeta = meta.copy(
            lastServerVersion = maxOf(meta.lastServerVersion, data.latestCursor),
            lastSyncTimestamp = System.currentTimeMillis()
        )
        syncQueueDao.saveSyncMeta(updatedMeta)
        return updatedMeta.lastServerVersion
    }

    /** 服务端的 locatorRange 形如 "start,end"；只有一段时起止相同（BUG-19）。 */
    private fun splitLocatorRange(raw: String): Pair<String, String> {
        if (raw.isBlank()) return "" to ""
        val comma = raw.lastIndexOf(',')
        if (comma <= 0) return raw to raw
        val start = raw.substring(0, comma)
        val end = raw.substring(comma + 1)
        // 形如 epubcfi(...) 的定位符内部也可能含逗号，只有两段都以定位符前缀开头时才拆
        if (!start.startsWith("epubcfi") && !start.startsWith("txt:") && !start.startsWith("pdf:")) {
            return raw to raw
        }
        return start to end
    }

    suspend fun retryDeadItems() {
        syncQueueDao.requeueDead()
    }

    suspend fun clearPendingQueue() {
        syncQueueDao.clearQueue()
    }

    private fun extractChapterIndex(locator: String): Int {
        val epubMatch = Regex("""\[ch(\d+)]""").find(locator)
        if (epubMatch != null) return epubMatch.groupValues[1].toIntOrNull()?.coerceAtLeast(1) ?: 1
        val txtMatch = Regex("""txt:c=(\d+)""").find(locator)
        if (txtMatch != null) return txtMatch.groupValues[1].toIntOrNull()?.coerceAtLeast(1) ?: 1
        val pdfMatch = Regex("""pdf:p=(\d+)""").find(locator)
        if (pdfMatch != null) return pdfMatch.groupValues[1].toIntOrNull()?.coerceAtLeast(1) ?: 1
        return 1
    }

    companion object {
        /** 服务端明确拒绝的次数上限，超过后标 DEAD 并在界面提示，而不是静默丢弃。 */
        const val MAX_RETRIES = 5
    }
}

/** BUG-30：复习评分同步队列的载荷。 */
data class ReviewSyncPayload(
    val uuid: String = "",
    val rating: Int = 3,
    val durationMs: Int = 4000
)
