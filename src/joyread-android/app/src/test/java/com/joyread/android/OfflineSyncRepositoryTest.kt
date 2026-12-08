package com.joyread.android

import com.joyread.android.data.local.AnnotationDao
import com.joyread.android.data.local.LocalAnnotationEntity
import com.joyread.android.data.local.LocalProgressEntity
import com.joyread.android.data.local.ProgressDao
import com.joyread.android.data.local.SyncMetaEntity
import com.joyread.android.data.local.SyncPendingQueueEntity
import com.joyread.android.data.local.SyncQueueDao
import com.joyread.android.data.remote.ApiEnvelope
import com.joyread.android.data.remote.JoyReadApi
import com.joyread.android.data.remote.RemoteAnnotationDto
import com.joyread.android.data.remote.RemoteProgressDto
import com.joyread.android.data.remote.SyncPullResponse
import com.joyread.android.data.remote.SyncPushRequest
import com.joyread.android.data.remote.SyncPushResponse
import com.joyread.android.data.remote.WebClipRequest
import com.joyread.android.data.remote.WebClipResponse
import com.joyread.android.data.repository.OfflineFirstRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test

/**
 * Android 端离线优先仓库、待同步队列与系统分享解析单元测试（AT-03 ~ AT-04）
 */
class OfflineSyncRepositoryTest {

    private class FakeProgressDao : ProgressDao {
        val store = mutableMapOf<Long, LocalProgressEntity>()
        override fun observeProgress(bookId: Long): Flow<LocalProgressEntity?> = flowOf(store[bookId])
        override suspend fun getProgress(bookId: Long): LocalProgressEntity? = store[bookId]
        override suspend fun upsertProgress(progress: LocalProgressEntity) {
            store[progress.bookId] = progress
        }
    }

    private class FakeAnnotationDao : AnnotationDao {
        val store = mutableMapOf<String, LocalAnnotationEntity>()
        override fun observeAnnotations(bookId: Long): Flow<List<LocalAnnotationEntity>> =
            flowOf(store.values.filter { it.bookId == bookId && !it.deleted })
        override suspend fun getByUuid(uuid: String): LocalAnnotationEntity? = store[uuid]
        override suspend fun upsert(annotation: LocalAnnotationEntity) {
            store[annotation.annotationUuid] = annotation
        }
        override suspend fun softDelete(uuid: String, ts: Long) {
            store[uuid]?.let { store[uuid] = it.copy(deleted = true, updatedAt = ts) }
        }
    }

    private class FakeSyncQueueDao : SyncQueueDao {
        val items = mutableListOf<SyncPendingQueueEntity>()
        val metas = mutableMapOf<Long, SyncMetaEntity>()
        override suspend fun fetchPendingBatch(limit: Int, maxRetries: Int): List<SyncPendingQueueEntity> =
            items.filter { (it.status == "PENDING" || it.status == "FAILED") && it.retryCount < maxRetries }.take(limit)
        override suspend fun enqueue(item: SyncPendingQueueEntity) { items.add(item) }
        override suspend fun markDone(ids: List<String>) {
            items.replaceAll { if (it.clientRequestId in ids) it.copy(status = "DONE") else it }
        }
        override suspend fun incrementRetry(id: String) {
            items.replaceAll { if (it.clientRequestId == id) it.copy(status = "FAILED", retryCount = it.retryCount + 1) else it }
        }
        override suspend fun getSyncMeta(userId: Long): SyncMetaEntity? = metas[userId]
        override suspend fun saveSyncMeta(meta: SyncMetaEntity) { metas[meta.userId] = meta }
    }

    private class FakeJoyReadApi : JoyReadApi {
        var pushedRequests = 0
        var pushedAnnotations = 0
        override suspend fun pushSync(bearerToken: String, request: SyncPushRequest): ApiEnvelope<SyncPushResponse> {
            pushedRequests += 1
            pushedAnnotations += request.annotationChanges.size
            return ApiEnvelope(200, "ok", SyncPushResponse(newCursor = 10L, serverTime = 1700000001000L))
        }
        override suspend fun pullSync(bearerToken: String, cursor: Long): ApiEnvelope<SyncPullResponse> {
            return ApiEnvelope(
                200,
                "ok",
                SyncPullResponse(
                    latestCursor = 12L,
                    progressUpdates = listOf(
                        RemoteProgressDto(
                            bookId = 1002L,
                            locator = "epubcfi(/6/12[ch05]!/4/2/1:0)",
                            progressPercent = 50.0,
                            currentChapterIndex = 5,
                            devicePlatform = "WEB",
                            syncVersion = 12L,
                            clientUpdatedAt = 9999999999999L
                        )
                    ),
                    annotations = listOf(
                        RemoteAnnotationDto(
                            uuid = "remote-anno-1",
                            bookId = 1002L,
                            locatorRange = "epubcfi(/6/12[ch05]!/4/2,/1:0,/1:12)",
                            quoteText = "跨端同步",
                            noteContent = "服务端拉取批注",
                            color = "YELLOW",
                            syncVersion = 12L,
                            deleted = false,
                            clientUpdatedAt = 9999999999999L
                        )
                    )
                )
            )
        }
        override suspend fun clipWebArticle(bearerToken: String, request: WebClipRequest): ApiEnvelope<WebClipResponse> {
            return ApiEnvelope(200, "ok", WebClipResponse(2001L, "Clip", "EPUB"))
        }
    }

    @Test
    fun `AT-03 offline write enqueues idempotent item and flushes cleanly when connected`() = runTest {
        val progressDao = FakeProgressDao()
        val annotationDao = FakeAnnotationDao()
        val queueDao = FakeSyncQueueDao()
        val api = FakeJoyReadApi()
        val repo = OfflineFirstRepository(progressDao, annotationDao, queueDao, api, "android-pixel-01")

        val queued = repo.saveProgressOffline(1002L, "epubcfi(/6/8[ch03]!/4/2/1:0)", 25.0, "第3章", 1700000000000L)
        repo.saveAnnotationOffline(
            LocalAnnotationEntity(
                annotationUuid = "local-anno-1",
                bookId = 1002L,
                startLocator = "epubcfi(/6/8[ch03]!/4/2/1:0)",
                endLocator = "epubcfi(/6/8[ch03]!/4/2/1:12)",
                quoteText = "离线划词",
                noteContent = "离线批注",
                updatedAt = 1700000000000L
            )
        )
        assertNotNull(queued.clientRequestId)
        assertEquals(2, queueDao.fetchPendingBatch().size)

        val flushed = repo.flushPendingQueue("Bearer test-jwt")
        assertEquals(2, flushed)
        assertEquals(2, api.pushedRequests)
        assertEquals(1, api.pushedAnnotations)
        assertFalse(progressDao.getProgress(1002L)!!.dirty)

        val latestVersion = repo.pullRemoteDelta("Bearer test-jwt", 101L)
        assertEquals(12L, latestVersion)
        assertEquals(50.0, progressDao.getProgress(1002L)!!.progressPct, 0.001)
        assertEquals("服务端拉取批注", annotationDao.getByUuid("remote-anno-1")?.noteContent)
    }

    @Test
    fun `AT-04 share receiver extracts clean http url from external shared text`() {
        val raw = "推荐一篇技术长文：(https://example.org/articles/joyread-sync?ref=wechat)."
        assertEquals("https://example.org/articles/joyread-sync?ref=wechat", ShareReceiverActivity.extractFirstHttpUrl(raw))
    }
}
