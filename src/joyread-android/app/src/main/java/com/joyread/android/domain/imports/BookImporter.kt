package com.joyread.android.domain.imports

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.joyread.android.data.auth.TokenStore
import com.joyread.android.data.local.BookDao
import com.joyread.android.data.local.ChapterDao
import com.joyread.android.data.local.LocalBookEntity
import com.joyread.android.data.remote.CompleteUploadRequest
import com.joyread.android.data.remote.JoyReadCloudApi
import com.joyread.android.data.remote.PreUploadRequest
import com.joyread.android.domain.parser.LocalBookImportParser
import com.joyread.android.ui.reader.ReaderAssetHost
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.util.Base64
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton

/** 导入结果，供界面与通知使用。 */
sealed interface ImportOutcome {
    data class Imported(val title: String, val chapterCount: Int, val bookId: Long) : ImportOutcome

    /** SHA-256 命中：这本书已经在书架里（或刚被从回收站恢复）。 */
    data class Duplicate(val title: String) : ImportOutcome

    data class Failed(val reason: String) : ImportOutcome
}

/**
 * A4：本地电子书导入用例。
 *
 * 从 ViewModel 里抽出来的原因：
 * 1. 导入要能被 WorkManager 的前台任务调用（用户切走后进程被回收也不会中断）；
 * 2. 逻辑集中在一处，ViewModel 只负责触发和提示。
 *
 * 内存策略：先流式复制到 cacheDir（边写边计数，超 100MB 中止），再从文件解析；
 * EPUB 走 ZipFile 随机访问，PDF 只读页数，TXT 有明确上限。
 */
@Singleton
class BookImporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val bookDao: BookDao,
    private val chapterDao: ChapterDao,
    private val cloudApi: JoyReadCloudApi,
    private val tokenStore: TokenStore
) {

    suspend fun import(uri: Uri, onProgress: suspend (Float, String) -> Unit = { _, _ -> }): ImportOutcome =
        withContext(Dispatchers.IO) {
            var tempFile: File? = null
            var savedFile: File? = null
            try {
                onProgress(0.02f, "读取文件信息…")
                val displayName = resolveDisplayName(uri)
                val cleanTitle = displayName.replace(Regex("(?i)\\.(epub|pdf|txt)$"), "")
                    .ifBlank { "未命名藏书" }

                val tempDir = File(context.cacheDir, "import").apply { mkdirs() }
                val temp = File(tempDir, "in-${System.currentTimeMillis()}.tmp")
                tempFile = temp

                onProgress(0.1f, "正在复制文件…")
                val copied = context.contentResolver.openInputStream(uri)?.use { input ->
                    temp.outputStream().use { output ->
                        copyWithLimit(input, output, MAX_IMPORT_BYTES) { fraction ->
                            onProgress(0.1f + fraction * 0.3f, "正在复制文件…")
                        }
                    }
                } ?: return@withContext ImportOutcome.Failed("无法读取所选文件")

                if (copied <= 0L) {
                    return@withContext ImportOutcome.Failed("文件为空或超过 100MB 容量限制")
                }

                onProgress(0.42f, "校验文件…")
                val sha256 = LocalBookImportParser.sha256Hex(temp)
                val existing = bookDao.getBookBySha256(sha256)
                if (existing != null) {
                    if (existing.deleted) {
                        bookDao.upsertBook(existing.copy(deleted = false, deletedAt = 0L))
                    }
                    return@withContext ImportOutcome.Duplicate(existing.title)
                }

                val newBookId = System.currentTimeMillis()
                val lowerName = displayName.lowercase()
                val booksDir = File(context.filesDir, "books").apply { mkdirs() }
                val head = readHead(temp, 8)
                val isPdf = lowerName.endsWith(".pdf") || head.startsWith("%PDF-")
                val isEpub = !isPdf && (lowerName.endsWith(".epub") || head.startsWith("PK"))
                val ext = when {
                    isPdf -> "pdf"
                    isEpub -> "epub"
                    else -> "txt"
                }
                val targetFile = File(booksDir, "$newBookId.$ext")

                onProgress(0.5f, "解析正文…")
                val parsed = when {
                    isPdf -> {
                        val pageCount = ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                            val renderer = android.graphics.pdf.PdfRenderer(pfd)
                            try {
                                renderer.pageCount
                            } finally {
                                renderer.close()
                            }
                        }
                        LocalBookImportParser.buildPdfChapters(newBookId, cleanTitle, pageCount, sha256)
                    }
                    isEpub -> {
                        // BUG-32：内嵌图片解到 filesDir/books/{id}/images，改写成 AssetLoader 可访问的 URL
                        val imageDir = File(booksDir, "$newBookId/images").apply { mkdirs() }
                        LocalBookImportParser.parseEpubFile(
                            bookId = newBookId,
                            fallbackTitle = cleanTitle,
                            file = temp,
                            sha256 = sha256,
                            imageSink = { zipPath, bytes ->
                                val safeName = zipPath.substringAfterLast('/')
                                    .replace(Regex("[^A-Za-z0-9._-]"), "_")
                                    .ifBlank { "img_${System.currentTimeMillis()}" }
                                try {
                                    File(imageDir, safeName).writeBytes(bytes)
                                    "${ReaderAssetHost.BOOK_ASSET_PREFIX}$newBookId/images/$safeName"
                                } catch (_: Exception) {
                                    null
                                }
                            }
                        )
                    }
                    else -> LocalBookImportParser.parseTxtFile(newBookId, cleanTitle, temp, sha256)
                }

                onProgress(0.8f, "写入书架…")
                if (!temp.renameTo(targetFile)) {
                    temp.copyTo(targetFile, overwrite = true)
                    temp.delete()
                }
                savedFile = targetFile

                bookDao.upsertBook(
                    LocalBookEntity(
                        bookId = newBookId,
                        title = parsed.title,
                        author = parsed.author,
                        format = parsed.format,
                        fileSha256 = parsed.sha256,
                        totalWords = parsed.totalWords,
                        localFilePath = targetFile.absolutePath,
                        shelfGroup = "本地导入",
                        cachedOffline = true,
                        updatedAt = System.currentTimeMillis(),
                        totalChapters = parsed.chapters.size,
                        readStatus = "WANT",
                        lastReadAt = 0L
                    )
                )
                chapterDao.upsertChapters(parsed.chapters)

                onProgress(0.9f, "同步到云端…")
                uploadToCloudIfAuthenticated(newBookId, displayName, parsed, targetFile)
                onProgress(1f, "导入完成")
                ImportOutcome.Imported(parsed.title, parsed.chapters.size, newBookId)
            } catch (e: Exception) {
                savedFile?.delete()
                ImportOutcome.Failed(e.message ?: "文件可能已损坏或格式不受支持")
            } finally {
                tempFile?.takeIf { it.exists() }?.delete()
            }
        }

    private fun resolveDisplayName(uri: Uri): String {
        var name = "导入书籍.txt"
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx)?.let { name = it }
                }
            }
        return name
    }

    private suspend fun copyWithLimit(
        input: InputStream,
        output: OutputStream,
        maxBytes: Long,
        onProgress: suspend (Float) -> Unit
    ): Long {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            total += read
            if (total > maxBytes) return -1L
            output.write(buffer, 0, read)
            onProgress((total.toFloat() / maxBytes).coerceIn(0f, 1f))
        }
        output.flush()
        return total
    }

    private fun readHead(file: File, count: Int): String {
        val buffer = ByteArray(count)
        val read = file.inputStream().use { it.read(buffer) }
        return if (read <= 0) "" else String(buffer, 0, read, Charsets.ISO_8859_1)
    }

    private suspend fun uploadToCloudIfAuthenticated(
        localBookId: Long,
        filename: String,
        parsed: LocalBookImportParser.ParsedBookPayload,
        file: File
    ) {
        val token = tokenStore.bearerOrNull() ?: return
        if (!file.exists() || file.length() > 8 * 1024 * 1024) return
        val bytes = file.readBytes()
        try {
            val pre = cloudApi.preUploadBook(
                token,
                PreUploadRequest(
                    filename = filename,
                    format = parsed.format,
                    fileHash = parsed.sha256,
                    fileSize = bytes.size.toLong()
                )
            )
            val remoteBookId = pre.data?.bookId ?: 0L
            if (pre.code == 200 && pre.data != null && remoteBookId > 0L) {
                if (!pre.data.instantHit) {
                    val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                    cloudApi.completeUploadBook(token, remoteBookId, CompleteUploadRequest(b64))
                }
                // BUG-26：记下云端 ID，后续进度与批注才能推到正确的书上
                bookDao.getBookById(localBookId)?.let { local ->
                    bookDao.upsertBook(local.copy(remoteBookId = remoteBookId))
                }
            }
        } catch (_: Exception) {
            // 离线优先：本地已可读，联网后下次同步再补传
        }
    }

    companion object {
        const val MAX_IMPORT_BYTES = 100L * 1024 * 1024
    }
}
