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
        override suspend fun fetchPendingBatch(limit: Int): List<SyncPendingQueueEntity> =
            items.filter { it.status == "PENDING" || it.status == "FAILED" }.take(limit)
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
        override suspend fun pushSync(bearerToken: String, request: SyncPushRequest): ApiEnvelope<SyncPushResponse> {
            pushedRequests += 1
            return ApiEnvelope(0, "ok", SyncPushResponse(serverVersion = 10L, conflictArchived = false, appliedLocator = request.locator))
        }
        override suspend fun pullSync(bearerToken: String, sinceVersion: Long): ApiEnvelope<SyncPullResponse> {
            return ApiEnvelope(
                0,
                "ok",
                SyncPullResponse(
                    latestServerVersion = 12L,
                    progresses = listOf(RemoteProgressDto(1002L, "epubcfi(/6/10[ch05]!/4/2/1:0)", 50.0, 12L, 9999999999999L)),
                    annotations = emptyList()
                )
            )
        }
        override suspend fun clipWebArticle(bearerToken: String, request: WebClipRequest): ApiEnvelope<WebClipResponse> {
            return ApiEnvelope(0, "ok", WebClipResponse(2001L, request.title ?: "Clip", "EPUB"))
        }
    }

    @Test
    fun `AT-03 offline write enqueues idempotent item and flushes cleanly when connected`() = runTest {
        val progressDao = FakeProgressDao()
        val queueDao = FakeSyncQueueDao()
        val api = FakeJoyReadApi()
        val repo = OfflineFirstRepository(progressDao, FakeAnnotationDao(), queueDao, api, "android-pixel-01")

        val queued = repo.saveProgressOffline(1002L, "epubcfi(/6/6[ch03]!/4/2/1:0)", 25.0, "第3章", 1700000000000L)
        assertNotNull(queued.clientRequestId)
        assertEquals(1, queueDao.fetchPendingBatch().size)

        val flushed = repo.flushPendingQueue("Bearer test-jwt")
        assertEquals(1, flushed)
        assertEquals(1, api.pushedRequests)
        assertFalse(progressDao.getProgress(1002L)!!.dirty)

        val latestVersion = repo.pullRemoteDelta("Bearer test-jwt", 101L)
        assertEquals(12L, latestVersion)
        assertEquals(50.0, progressDao.getProgress(1002L)!!.progressPct, 0.001)
    }

    @Test
    fun `AT-04 share receiver extracts clean http url from external shared text`() {
        val raw = "推荐一篇技术长文：https://example.org/articles/joyread-sync?ref=wechat 快来看看"
        assertEquals("https://example.org/articles/joyread-sync?ref=wechat", ShareReceiverActivity.extractFirstHttpUrl(raw))
    }
}
