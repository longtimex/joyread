package com.joyread.android.data.repository

import com.joyread.android.data.local.AnnotationDao
import com.joyread.android.data.local.LocalAnnotationEntity
import com.joyread.android.data.local.LocalProgressEntity
import com.joyread.android.data.local.ProgressDao
import com.joyread.android.data.local.SyncMetaEntity
import com.joyread.android.data.local.SyncPendingQueueEntity
import com.joyread.android.data.local.SyncQueueDao
import com.joyread.android.data.remote.JoyReadApi
import com.joyread.android.data.remote.SyncPushRequest
import java.util.UUID

/**
 * 离线优先数据仓库（Offline-First Single Source of Truth）
 * 1. 所有翻页与批注写入优先落盘 Room 本地库，保障无网秒开、零阻塞；
 * 2. 同步将变更封包写入 sync_pending_queue（携带 UUID clientRequestId）；
 * 3. 网络恢复后由 SyncWorker 顺序冲刷并按服务端最新 serverVersion 执行增量拉取与 LWW 合并。
 */
class OfflineFirstRepository(
    private val progressDao: ProgressDao,
    private val annotationDao: AnnotationDao,
    private val syncQueueDao: SyncQueueDao,
    private val api: JoyReadApi,
    private val deviceId: String
) {

    suspend fun saveProgressOffline(
        bookId: Long,
        locator: String,
        progressPct: Double,
        chapterTitle: String,
        nowMillis: Long = System.currentTimeMillis()
    ): SyncPendingQueueEntity {
        val existing = progressDao.getProgress(bookId)
        val nextVersion = (existing?.version ?: 0L) + 1L
        val entity = LocalProgressEntity(
            bookId = bookId,
            locator = locator,
            progressPct = progressPct.coerceIn(0.0, 100.0),
            chapterTitle = chapterTitle,
            version = nextVersion,
            clientUpdatedAt = nowMillis,
            lastSyncedAt = existing?.lastSyncedAt ?: 0L,
            dirty = true
        )
        progressDao.upsertProgress(entity)

        val requestId = UUID.randomUUID().toString()
        val payload = """{"bookId":$bookId,"locator":"$locator","progressPct":$progressPct,"clientUpdatedAt":$nowMillis}"""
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
            payloadJson = """{"uuid":"${annotation.annotationUuid}","bookId":${annotation.bookId}}""",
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
            if (item.entityType == "PROGRESS") {
                val bookId = item.entityKey.toLongOrNull() ?: continue
                val local = progressDao.getProgress(bookId) ?: continue
                val resp = api.pushSync(
                    bearerToken = bearerToken,
                    request = SyncPushRequest(
                        clientRequestId = item.clientRequestId,
                        deviceId = deviceId,
                        bookId = local.bookId,
                        locator = local.locator,
                        progressPct = local.progressPct,
                        clientUpdatedAt = local.clientUpdatedAt
                    )
                )
                if (resp.code == 0 && resp.data != null) {
                    progressDao.upsertProgress(
                        local.copy(
                            version = resp.data.serverVersion,
                            locator = resp.data.appliedLocator,
                            lastSyncedAt = System.currentTimeMillis(),
                            dirty = false
                        )
                    )
                    doneIds.add(item.clientRequestId)
                } else {
                    syncQueueDao.incrementRetry(item.clientRequestId)
                }
            } else {
                doneIds.add(item.clientRequestId)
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
        val data = resp.data ?: return meta.lastServerVersion

        for (remote in data.progresses) {
            val local = progressDao.getProgress(remote.bookId)
            if (local == null || remote.updatedAt >= local.clientUpdatedAt) {
                progressDao.upsertProgress(
                    LocalProgressEntity(
                        bookId = remote.bookId,
                        locator = remote.locator,
                        progressPct = remote.progressPct,
                        chapterTitle = local?.chapterTitle ?: "",
                        version = remote.version,
                        clientUpdatedAt = remote.updatedAt,
                        lastSyncedAt = System.currentTimeMillis(),
                        dirty = false
                    )
                )
            }
        }

        val updatedMeta = meta.copy(
            lastServerVersion = maxOf(meta.lastServerVersion, data.latestServerVersion),
            lastSyncTimestamp = System.currentTimeMillis()
        )
        syncQueueDao.saveSyncMeta(updatedMeta)
        return updatedMeta.lastServerVersion
    }
}
