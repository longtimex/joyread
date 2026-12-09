package com.joyread.android.domain.clip

import com.joyread.android.data.auth.TokenStore
import com.joyread.android.data.local.BookDao
import com.joyread.android.data.local.ChapterDao
import com.joyread.android.data.local.LocalBookEntity
import com.joyread.android.data.remote.JoyReadApi
import com.joyread.android.data.remote.WebClipRequest
import com.joyread.android.domain.parser.LocalBookImportParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject
import javax.inject.Singleton

/** 剪藏结果，供界面给出准确反馈。 */
sealed interface ClipResult {
    data class Added(val title: String, val chapterCount: Int) : ClipResult

    /** SHA-256 命中：这篇长文已经在书架里了。 */
    data class Duplicate(val title: String, val shelfGroup: String) : ClipResult

    data object InvalidUrl : ClipResult

    data class Failed(val reason: String) : ClipResult
}

/**
 * 网页长文一键剪藏（FR-02-7）。
 *
 * BUG-10：原来剪藏逻辑写在 ViewModel 里，系统分享只能把 URL 塞进 SharedPreferences，
 * 而这份队列只在 ViewModel 初始化和同意隐私政策时被读取 —— 用户在微信里分享完回到微信，
 * 应用不会重新初始化，于是这篇长文要等下次冷启动才被处理。
 *
 * 现在把逻辑抽成独立用例：界面（ViewModel）和后台任务（[com.joyread.android.data.sync.WebClipWorker]）
 * 走同一份实现，分享时直接提交 WorkManager 就能立刻剪藏。
 */
@Singleton
class WebClipper @Inject constructor(
    private val bookDao: BookDao,
    private val chapterDao: ChapterDao,
    private val okHttpClient: OkHttpClient,
    private val syncApi: JoyReadApi,
    private val tokenStore: TokenStore
) {

    suspend fun clip(url: String, providedContent: String = ""): ClipResult = withContext(Dispatchers.IO) {
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("http://", true) && !cleanUrl.startsWith("https://", true)) {
            return@withContext ClipResult.InvalidUrl
        }

        var rawHtml = providedContent.trim()
        if (rawHtml.isBlank()) {
            rawHtml = fetchHtml(cleanUrl)
        }

        val newBookId = System.currentTimeMillis()
        val parsed = try {
            LocalBookImportParser.parseClippedWebArticle(newBookId, cleanUrl, rawHtml)
        } catch (_: Exception) {
            return@withContext ClipResult.Failed("正文抽取失败")
        }

        val existing = bookDao.getBookBySha256(parsed.sha256)
        if (existing != null) {
            return@withContext ClipResult.Duplicate(existing.title, existing.shelfGroup)
        }

        val clippedBook = LocalBookEntity(
            bookId = newBookId,
            title = parsed.title,
            author = parsed.author,
            format = "EPUB",
            fileSha256 = parsed.sha256,
            totalWords = parsed.totalWords,
            localFilePath = null,
            shelfGroup = "稍后阅读",
            cachedOffline = true,
            updatedAt = System.currentTimeMillis(),
            totalChapters = parsed.chapters.size,
            readStatus = "WANT",
            lastReadAt = 0L,
            sourceUrl = cleanUrl
        )
        bookDao.upsertBook(clippedBook)
        chapterDao.upsertChapters(parsed.chapters)

        // 已登录时同时提交给服务端，并记下云端书 ID（BUG-26）
        val token = tokenStore.bearerOrNull()
        if (token != null) {
            try {
                val resp = syncApi.clipWebArticle(token, WebClipRequest(cleanUrl, rawHtml))
                val remoteBookId = resp.data?.bookId ?: 0L
                if (resp.code == 200 && remoteBookId > 0L) {
                    bookDao.getBookById(newBookId)?.let {
                        bookDao.upsertBook(it.copy(remoteBookId = remoteBookId))
                    }
                }
            } catch (_: Exception) {
                // 离线优先：本地已经能读，联网后下次同步再补
            }
        }

        ClipResult.Added(parsed.title, parsed.chapters.size)
    }

    private fun fetchHtml(url: String): String = try {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "JoyRead-Android-Clipper/1.2")
            .get()
            .build()
        okHttpClient.newCall(request).execute().use { resp ->
            if (resp.isSuccessful) resp.body?.string().orEmpty() else ""
        }
    } catch (_: Exception) {
        // 网络不可达时退化成「按 URL 生成摘要占位成书」，至少不丢链接
        ""
    }
}
