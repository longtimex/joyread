package com.joyread.android

import com.joyread.android.data.local.AnnotationDao
import com.joyread.android.data.local.BookDao
import com.joyread.android.data.local.LocalAnnotationEntity
import com.joyread.android.data.local.LocalBookEntity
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
import com.joyread.android.data.repository.RemoteBookOps
import com.joyread.android.data.repository.RemoteReviewOps
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException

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

    private class FakeBookDao : BookDao {
        val store = mutableMapOf<Long, LocalBookEntity>()
        override fun observeAllBooks(): Flow<List<LocalBookEntity>> =
            flowOf(store.values.filter { !it.deleted })
        override fun observeDeletedBooks(): Flow<List<LocalBookEntity>> =
            flowOf(store.values.filter { it.deleted })
        override suspend fun countAllBooksIncludingDeleted(): Int = store.size
        override suspend fun getBookById(bookId: Long): LocalBookEntity? = store[bookId]
        override suspend fun getBookBySha256(sha256: String): LocalBookEntity? =
            store.values.firstOrNull { it.fileSha256 == sha256 }
        override suspend fun getBookByRemoteId(remoteBookId: Long): LocalBookEntity? =
            store.values.firstOrNull { it.remoteBookId == remoteBookId && remoteBookId > 0L }
        override suspend fun getBooksWithRemoteId(): List<LocalBookEntity> =
            store.values.filter { it.remoteBookId > 0L }
        override suspend fun upsertBooks(books: List<LocalBookEntity>) {
            books.forEach { store[it.bookId] = it }
        }
        override suspend fun upsertBook(book: LocalBookEntity) {
            store[book.bookId] = book
        }
        override suspend fun deletePermanently(bookId: Long) {
            store.remove(bookId)
        }
        override suspend fun clearAll() = store.clear()

        // 级联删除相关（BUG-09）：单元测试里只需要保证能编译并记录调用
        val cascadedBookIds = mutableListOf<Long>()
        override suspend fun deleteChaptersOf(bookId: Long) { cascadedBookIds.add(bookId) }
        override suspend fun deleteProgressOf(bookId: Long) { cascadedBookIds.add(bookId) }
        override suspend fun deleteBookmarksOf(bookId: Long) { cascadedBookIds.add(bookId) }
        override suspend fun deleteCardsOf(bookId: Long) { cascadedBookIds.add(bookId) }
        override suspend fun deleteAnnotationsOf(bookId: Long) { cascadedBookIds.add(bookId) }
        override suspend fun deleteQueueOf(bookId: Long, bookKey: String) { cascadedBookIds.add(bookId) }
    }

    private class FakeSyncQueueDao : SyncQueueDao {
        val items = mutableListOf<SyncPendingQueueEntity>()
        val metas = mutableMapOf<Long, SyncMetaEntity>()
        override suspend fun fetchPendingBatch(limit: Int, maxRetries: Int): List<SyncPendingQueueEntity> =
            items.filter { (it.status == "PENDING" || it.status == "FAILED") && it.retryCount < maxRetries }
                .sortedBy { it.createdAt }
                .take(limit)
        override suspend fun countPending(maxRetries: Int): Int =
            items.count { (it.status == "PENDING" || it.status == "FAILED") && it.retryCount < maxRetries }
        override suspend fun enqueue(item: SyncPendingQueueEntity) { items.add(item) }
        override suspend fun markDone(ids: List<String>) {
            items.replaceAll { if (it.clientRequestId in ids) it.copy(status = "DONE") else it }
        }
        override suspend fun incrementRetry(id: String) {
            items.replaceAll { if (it.clientRequestId == id) it.copy(status = "FAILED", retryCount = it.retryCount + 1) else it }
        }
        override suspend fun markDead(id: String) {
            items.replaceAll { if (it.clientRequestId == id) it.copy(status = "DEAD") else it }
        }
        override suspend fun fetchDeadBatch(limit: Int): List<SyncPendingQueueEntity> =
            items.filter { it.status == "DEAD" }.take(limit)
        override suspend fun requeueDead(): Int {
            var n = 0
            items.replaceAll {
                if (it.status == "DEAD") {
                    n += 1
                    it.copy(status = "PENDING", retryCount = 0)
                } else {
                    it
                }
            }
            return n
        }
        override suspend fun clearQueue() = items.clear()
        override suspend fun supersedePendingProgress(entityKey: String) {
            items.replaceAll {
                if (it.entityType == "PROGRESS" && it.entityKey == entityKey &&
                    (it.status == "PENDING" || it.status == "FAILED")
                ) {
                    it.copy(status = "DONE")
                } else {
                    it
                }
            }
        }
        override suspend fun getSyncMeta(userId: Long): SyncMetaEntity? = metas[userId]
        override suspend fun saveSyncMeta(meta: SyncMetaEntity) { metas[meta.userId] = meta }
    }

    private class FakeJoyReadApi : JoyReadApi {
        var pushedRequests = 0
        var pushedAnnotations = 0
        var lastPushRequest: SyncPushRequest? = null
        /** 设置后每次推送都抛出该异常，用于验证错误分类。 */
        var failure: Throwable? = null

        override suspend fun pushSync(bearerToken: String, request: SyncPushRequest): ApiEnvelope<SyncPushResponse> {
            failure?.let { throw it }
            pushedRequests += 1
            pushedAnnotations += request.annotationChanges.size
            lastPushRequest = request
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

    private class FakeRemoteBookOps : RemoteBookOps {
        val recycleBinCalls = mutableListOf<Long>()
        val restoreCalls = mutableListOf<Long>()
        override suspend fun moveToRecycleBin(bearerToken: String, bookId: Long): Boolean {
            recycleBinCalls.add(bookId)
            return true
        }
        override suspend fun restore(bearerToken: String, bookId: Long): Boolean {
            restoreCalls.add(bookId)
            return true
        }
    }

    private class FakeRemoteReviewOps : RemoteReviewOps {
        val submitted = mutableListOf<Triple<String, Int, Int>>()
        override suspend fun submitReview(
            bearerToken: String,
            cardUuid: String,
            rating: Int,
            durationMs: Int
        ): Boolean {
            submitted.add(Triple(cardUuid, rating, durationMs))
            return true
        }
    }

    private suspend fun seedBook(bookDao: FakeBookDao, localBookId: Long, remoteBookId: Long) {
        bookDao.upsertBook(
            LocalBookEntity(
                bookId = localBookId,
                title = "测试书",
                author = "作者",
                format = "EPUB",
                fileSha256 = "sha-$localBookId",
                totalWords = 1000,
                localFilePath = null,
                remoteBookId = remoteBookId
            )
        )
    }

    private fun newRepo(
        progressDao: FakeProgressDao,
        annotationDao: FakeAnnotationDao,
        bookDao: FakeBookDao,
        queueDao: FakeSyncQueueDao,
        api: FakeJoyReadApi,
        bookOps: FakeRemoteBookOps = FakeRemoteBookOps(),
        reviewOps: FakeRemoteReviewOps = FakeRemoteReviewOps()
    ) = OfflineFirstRepository(
        progressDao, annotationDao, queueDao, bookDao, api, bookOps, reviewOps, "android-pixel-01"
    )

    @Test
    fun `AT-03 offline write enqueues idempotent item and flushes cleanly when connected`() = runTest {
        val progressDao = FakeProgressDao()
        val annotationDao = FakeAnnotationDao()
        val bookDao = FakeBookDao()
        val queueDao = FakeSyncQueueDao()
        val api = FakeJoyReadApi()
        seedBook(bookDao, 1002L, remoteBookId = 1002L)
        val repo = newRepo(progressDao, annotationDao, bookDao, queueDao, api)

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
        assertEquals(2, flushed.pushed)
        assertEquals(2, api.pushedRequests)
        assertEquals(1, api.pushedAnnotations)
        assertFalse(progressDao.getProgress(1002L)!!.dirty)

        val latestVersion = repo.pullRemoteDelta("Bearer test-jwt", 101L)
        assertEquals(12L, latestVersion)
        assertEquals(50.0, progressDao.getProgress(1002L)!!.progressPct, 0.001)
        assertEquals("服务端拉取批注", annotationDao.getByUuid("remote-anno-1")?.noteContent)
    }

    /**
     * BUG-01：断网时不能消耗重试次数，否则 WorkManager 重试几轮就把改动永久放弃，
     * 界面上还会显示「0 条待同步」。
     */
    @Test
    fun `AT-05 network failure does not consume retry budget`() = runTest {
        val progressDao = FakeProgressDao()
        val annotationDao = FakeAnnotationDao()
        val bookDao = FakeBookDao()
        val queueDao = FakeSyncQueueDao()
        val api = FakeJoyReadApi()
        seedBook(bookDao, 1002L, remoteBookId = 1002L)
        val repo = newRepo(progressDao, annotationDao, bookDao, queueDao, api)

        repo.saveProgressOffline(1002L, "epubcfi(/6/8[ch03]!/4/2/1:0)", 25.0, "第3章", 1700000000000L)
        api.failure = IOException("offline")

        repeat(6) {
            val result = repo.flushPendingQueue("Bearer test-jwt")
            assertTrue(result.networkError)
            assertEquals(0, result.pushed)
        }
        val item = queueDao.items.first()
        assertEquals(0, item.retryCount)
        assertEquals("PENDING", item.status)
        assertEquals(1, queueDao.countPending())
    }

    /** BUG-01：服务端明确拒绝才累计次数，超过上限标 DEAD 并计入「未能同步」。 */
    @Test
    fun `AT-06 server rejection eventually marks item dead but never silently drops it`() = runTest {
        val progressDao = FakeProgressDao()
        val annotationDao = FakeAnnotationDao()
        val bookDao = FakeBookDao()
        val queueDao = FakeSyncQueueDao()
        val api = FakeJoyReadApi()
        seedBook(bookDao, 1002L, remoteBookId = 1002L)
        val repo = newRepo(progressDao, annotationDao, bookDao, queueDao, api)

        repo.saveProgressOffline(1002L, "epubcfi(/6/8[ch03]!/4/2/1:0)", 25.0, "第3章", 1700000000000L)
        api.failure = httpError(400, """{"code":40001,"message":"参数校验失败"}""")

        repeat(6) { repo.flushPendingQueue("Bearer test-jwt") }

        val item = queueDao.items.first()
        assertEquals("DEAD", item.status)
        // 标 DEAD 后仍留在库里，可以在界面上提示并重新排队
        assertEquals(1, queueDao.fetchDeadBatch(10).size)
        assertEquals(1, queueDao.requeueDead())
        assertEquals("PENDING", queueDao.items.first().status)
        assertEquals(0, queueDao.items.first().retryCount)
    }

    /** BUG-26：本地书还没有云端 ID 时不能推送，否则数据会写进一本「不存在的书」。 */
    @Test
    fun `AT-07 progress of book without remote id waits instead of pushing`() = runTest {
        val progressDao = FakeProgressDao()
        val annotationDao = FakeAnnotationDao()
        val bookDao = FakeBookDao()
        val queueDao = FakeSyncQueueDao()
        val api = FakeJoyReadApi()
        seedBook(bookDao, 2001L, remoteBookId = 0L)
        val repo = newRepo(progressDao, annotationDao, bookDao, queueDao, api)

        repo.saveProgressOffline(2001L, "epubcfi(/6/8[ch03]!/4/2/1:0)", 25.0, "第3章", 1700000000000L)
        val result = repo.flushPendingQueue("Bearer test-jwt")

        assertEquals(0, result.pushed)
        assertEquals(0, api.pushedRequests)
        assertEquals("PENDING", queueDao.items.first().status)
        assertEquals(0, queueDao.items.first().retryCount)

        // 上传拿到云端 ID 后，同一份进度就能推上去了
        bookDao.upsertBook(bookDao.getBookById(2001L)!!.copy(remoteBookId = 9001L))
        val afterUpload = repo.flushPendingQueue("Bearer test-jwt")
        assertEquals(1, afterUpload.pushed)
        assertEquals(9001L, api.lastPushRequest!!.progressUpdates.first().bookId)
    }

    /** BUG-02/03：编辑保留版本号，删除与恢复都要入队。 */
    @Test
    fun `AT-08 annotation delete and restore are enqueued for sync`() = runTest {
        val progressDao = FakeProgressDao()
        val annotationDao = FakeAnnotationDao()
        val bookDao = FakeBookDao()
        val queueDao = FakeSyncQueueDao()
        val api = FakeJoyReadApi()
        seedBook(bookDao, 1002L, remoteBookId = 1002L)
        val repo = newRepo(progressDao, annotationDao, bookDao, queueDao, api)

        repo.saveAnnotationOffline(
            LocalAnnotationEntity(
                annotationUuid = "anno-1",
                bookId = 1002L,
                startLocator = "epubcfi(/6/8!/4/2/1:0)",
                endLocator = "epubcfi(/6/8!/4/2/1:12)",
                quoteText = "原文",
                noteContent = "笔记",
                version = 7L,
                updatedAt = 1700000000000L,
                chapterIndex = 3
            )
        )
        repo.softDeleteAnnotationOffline("anno-1", 1700000002000L)
        assertEquals(2, queueDao.items.size)
        assertTrue(annotationDao.getByUuid("anno-1")!!.deleted)

        repo.restoreAnnotationOffline("anno-1", 1700000003000L)
        assertEquals(3, queueDao.items.size)
        assertFalse(annotationDao.getByUuid("anno-1")!!.deleted)
        // 删除/恢复都不能把 version 重置回 1，否则服务端每次都判定为冲突
        assertEquals(7L, annotationDao.getByUuid("anno-1")!!.version)

        repo.flushPendingQueue("Bearer test-jwt")
        val pushed = api.lastPushRequest!!.annotationChanges.first()
        assertEquals(1002L, pushed.bookId)
        assertEquals(3, pushed.chapterIndex)
    }

    /**
     * BUG-08：删除/恢复书籍走同步队列。
     * 原先云端删除挂在 5 秒撤销倒计时的协程里，倒计时被取消或进程退出就永远不执行。
     */
    @Test
    fun `AT-09 book delete and restore are queued and pushed with remote id`() = runTest {
        val progressDao = FakeProgressDao()
        val annotationDao = FakeAnnotationDao()
        val bookDao = FakeBookDao()
        val queueDao = FakeSyncQueueDao()
        val api = FakeJoyReadApi()
        val bookOps = FakeRemoteBookOps()
        seedBook(bookDao, 1002L, remoteBookId = 9001L)
        val repo = newRepo(progressDao, annotationDao, bookDao, queueDao, api, bookOps)

        repo.queueBookDelete(1002L, 1_700_000_000_000L)
        repo.queueBookRestore(1002L, 1_700_000_005_000L)
        assertEquals(2, queueDao.countPending())

        val result = repo.flushPendingQueue("Bearer test-jwt")

        assertEquals(2, result.pushed)
        assertEquals(listOf(9001L), bookOps.recycleBinCalls)
        assertEquals(listOf(9001L), bookOps.restoreCalls)
    }

    /** 从未上传成功的书，服务端根本没有它，回收站操作直接算完成，不能占着队列。 */
    @Test
    fun `AT-10 book delete without remote id completes without calling server`() = runTest {
        val progressDao = FakeProgressDao()
        val annotationDao = FakeAnnotationDao()
        val bookDao = FakeBookDao()
        val queueDao = FakeSyncQueueDao()
        val api = FakeJoyReadApi()
        val bookOps = FakeRemoteBookOps()
        seedBook(bookDao, 2001L, remoteBookId = 0L)
        val repo = newRepo(progressDao, annotationDao, bookDao, queueDao, api, bookOps)

        repo.queueBookDelete(2001L, 1_700_000_000_000L)
        val result = repo.flushPendingQueue("Bearer test-jwt")

        assertEquals(1, result.pushed)
        assertTrue(bookOps.recycleBinCalls.isEmpty())
    }

    /** BUG-30：复习评分要入队回传服务端，否则 Web 端永远显示待复习。 */
    @Test
    fun `AT-11 review rating is queued and submitted with card uuid`() = runTest {
        val progressDao = FakeProgressDao()
        val annotationDao = FakeAnnotationDao()
        val bookDao = FakeBookDao()
        val queueDao = FakeSyncQueueDao()
        val api = FakeJoyReadApi()
        val reviewOps = FakeRemoteReviewOps()
        val repo = newRepo(progressDao, annotationDao, bookDao, queueDao, api, reviewOps = reviewOps)

        val queued = repo.queueReviewSubmit("card-uuid-1", rating = 4, durationMs = 3200, nowMillis = 1_700_000_000_000L)
        assertNotNull(queued)

        val result = repo.flushPendingQueue("Bearer test-jwt")

        assertEquals(1, result.pushed)
        assertEquals(Triple("card-uuid-1", 4, 3200), reviewOps.submitted.first())
    }

    /** 还没上传成功的卡片没有 uuid，不能入队，否则服务端会拒绝并浪费重试次数。 */
    @Test
    fun `AT-12 review rating without card uuid is ignored`() = runTest {
        val progressDao = FakeProgressDao()
        val annotationDao = FakeAnnotationDao()
        val bookDao = FakeBookDao()
        val queueDao = FakeSyncQueueDao()
        val api = FakeJoyReadApi()
        val reviewOps = FakeRemoteReviewOps()
        val repo = newRepo(progressDao, annotationDao, bookDao, queueDao, api, reviewOps = reviewOps)

        val queued = repo.queueReviewSubmit("", rating = 3)

        assertEquals(null, queued)
        assertEquals(0, queueDao.countPending())
    }

    @Test
    fun `AT-04 share receiver extracts clean http url from external shared text`() {
        val raw = "推荐一篇技术长文：(https://example.org/articles/joyread-sync?ref=wechat)."
        assertEquals("https://example.org/articles/joyread-sync?ref=wechat", ShareReceiverActivity.extractFirstHttpUrl(raw))
    }

    private fun httpError(code: Int, body: String): HttpException {
        val response = Response.error<Any>(
            code,
            body.toResponseBody("application/json".toMediaType())
        )
        return HttpException(response)
    }
}
