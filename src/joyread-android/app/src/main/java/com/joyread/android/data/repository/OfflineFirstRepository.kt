package com.joyread.android.data.repository

import com.google.gson.Gson
import com.joyread.android.data.local.AnnotationDao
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
import java.util.UUID
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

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
    private val api: JoyReadApi,
    @Named("deviceId") private val deviceId: String
) {
    private val gson = Gson()

    suspend fun saveProgressOffline(
        bookId: Long,
        locator: String,
        progressPct: Double,
        chapterTitle: String,
        nowMillis: Long = System.currentTimeMillis()
    ): SyncPendingQueueEntity {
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
    }

    suspend fun saveAnnotationOffline(annotation: LocalAnnotationEntity): SyncPendingQueueEntity {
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

    suspend fun flushPendingQueue(bearerToken: String): Int {
        val pending = syncQueueDao.fetchPendingBatch(50)
        val doneIds = mutableListOf<String>()
        for (item in pending) {
            try {
                when (item.entityType) {
                    "PROGRESS" -> {
                        val bookId = item.entityKey.toLongOrNull() ?: continue
                        val local = progressDao.getProgress(bookId) ?: continue
                        val resp = api.pushSync(
                            bearerToken = bearerToken,
                            request = SyncPushRequest(
                                clientRequestId = item.clientRequestId,
                                deviceId = deviceId,
                                progressUpdates = listOf(
                                    ProgressUpdatePayload(
                                        bookId = local.bookId,
                                        locator = local.locator,
                                        progressPercent = local.progressPct,
                                        currentChapterIndex = extractChapterIndex(local.locator),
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
                            doneIds.add(item.clientRequestId)
                        } else {
                            syncQueueDao.incrementRetry(item.clientRequestId)
                        }
                    }

                    "ANNOTATION" -> {
                        val local = annotationDao.getByUuid(item.entityKey) ?: continue
                        val resp = api.pushSync(
                            bearerToken = bearerToken,
                            request = SyncPushRequest(
                                clientRequestId = item.clientRequestId,
                                deviceId = deviceId,
                                annotationChanges = listOf(
                                    AnnotationChangePayload(
                                        uuid = local.annotationUuid,
                                        bookId = local.bookId,
                                        type = "HIGHLIGHT",
                                        chapterIndex = extractChapterIndex(local.startLocator),
                                        locatorRange = local.startLocator,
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
                            doneIds.add(item.clientRequestId)
                        } else {
                            syncQueueDao.incrementRetry(item.clientRequestId)
                        }
                    }

                    else -> {
                        syncQueueDao.incrementRetry(item.clientRequestId)
                    }
                }
            } catch (_: Exception) {
                syncQueueDao.incrementRetry(item.clientRequestId)
            }
        }
        if (doneIds.isNotEmpty()) {
            syncQueueDao.markDone(doneIds)
        }
        return doneIds.size
    }

    suspend fun pullRemoteDelta(bearerToken: String, userId: Long): Long {
        val meta = syncQueueDao.getSyncMeta(userId) ?: SyncMetaEntity(userId = userId, deviceId = deviceId)
        val resp = api.pullSync(bearerToken, meta.lastServerVersion)
        if (resp.code != 200) return meta.lastServerVersion
        val data = resp.data ?: return meta.lastServerVersion

        for (remote in data.progressUpdates) {
            val local = progressDao.getProgress(remote.bookId)
            if (local == null || remote.clientUpdatedAt >= local.clientUpdatedAt) {
                progressDao.upsertProgress(
                    LocalProgressEntity(
                        bookId = remote.bookId,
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
            val local = annotationDao.getByUuid(remoteAnno.uuid)
            if (local == null || remoteAnno.clientUpdatedAt >= local.updatedAt) {
                annotationDao.upsert(
                    LocalAnnotationEntity(
                        annotationUuid = remoteAnno.uuid,
                        bookId = remoteAnno.bookId,
                        startLocator = remoteAnno.locatorRange,
                        endLocator = remoteAnno.locatorRange,
                        quoteText = remoteAnno.quoteText,
                        noteContent = remoteAnno.noteContent,
                        color = remoteAnno.color,
                        version = remoteAnno.syncVersion,
                        deleted = remoteAnno.deleted,
                        updatedAt = remoteAnno.clientUpdatedAt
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

    private fun extractChapterIndex(locator: String): Int {
        val epubMatch = Regex("""\[ch(\d+)]""").find(locator)
        if (epubMatch != null) return epubMatch.groupValues[1].toIntOrNull()?.coerceAtLeast(1) ?: 1
        val txtMatch = Regex("""txt:c=(\d+)""").find(locator)
        if (txtMatch != null) return txtMatch.groupValues[1].toIntOrNull()?.coerceAtLeast(1) ?: 1
        val pdfMatch = Regex("""pdf:p=(\d+)""").find(locator)
        if (pdfMatch != null) return pdfMatch.groupValues[1].toIntOrNull()?.coerceAtLeast(1) ?: 1
        return 1
    }
}
