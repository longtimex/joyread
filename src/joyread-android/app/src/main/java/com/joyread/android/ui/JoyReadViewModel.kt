package com.joyread.android.ui

import android.content.Context
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.Base64
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.gson.GsonBuilder
import com.joyread.android.data.local.AnnotationDao
import com.joyread.android.data.local.AnnotationQueryDao
import com.joyread.android.data.local.BookDao
import com.joyread.android.data.local.BookmarkDao
import com.joyread.android.data.local.ChapterDao
import com.joyread.android.data.local.ColdStartSeedData
import com.joyread.android.data.local.LocalAnnotationEntity
import com.joyread.android.data.local.LocalBadgeEntity
import com.joyread.android.data.local.LocalBookChapterEntity
import com.joyread.android.data.local.LocalBookEntity
import com.joyread.android.data.local.LocalBookmarkEntity
import com.joyread.android.data.local.LocalClubEntity
import com.joyread.android.data.local.LocalClubPostEntity
import com.joyread.android.data.local.LocalDailyStatEntity
import com.joyread.android.data.local.LocalProgressEntity
import com.joyread.android.data.local.LocalReviewCardEntity
import com.joyread.android.data.local.LocalReviewLogEntity
import com.joyread.android.data.local.ProgressQueryDao
import com.joyread.android.data.local.ReviewCardDao
import com.joyread.android.data.local.StatsAndClubDao
import com.joyread.android.data.prefs.JoyReadPreferences
import com.joyread.android.data.remote.AuthLoginRequest
import com.joyread.android.data.remote.AuthRegisterRequest
import com.joyread.android.data.remote.CompleteUploadRequest
import com.joyread.android.data.remote.CreateCardRequest
import com.joyread.android.data.remote.CreateClubRequest
import com.joyread.android.data.remote.HeartbeatRequest
import com.joyread.android.data.remote.JoinClubRequest
import com.joyread.android.data.remote.JoyReadApi
import com.joyread.android.data.remote.JoyReadCloudApi
import com.joyread.android.data.remote.PreUploadRequest
import com.joyread.android.data.remote.PublishClubPostRequest
import com.joyread.android.data.remote.UserDeviceDto
import com.joyread.android.data.remote.WebClipRequest
import com.joyread.android.data.repository.OfflineFirstRepository
import com.joyread.android.data.sync.SyncWorker
import com.joyread.android.domain.parser.LocalBookImportParser
import com.joyread.android.domain.sm2.Sm2Scheduler
import com.joyread.android.ui.widget.JoyReadWidgetProvider
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets
import java.time.LocalDate
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject

data class UndoBannerState(
    val id: String,
    val message: String,
    val secondsLeft: Int
)

data class AiCompanionSessionUi(
    val loading: Boolean = false,
    val sceneType: String = "SUMMARY",
    val question: String = "",
    val answer: String = "",
    val citations: List<String> = emptyList(),
    val errorMessage: String? = null
)

data class GraphNodeUi(
    val id: String,
    val label: String,
    val category: String // BOOK / NOTE / TAG / CONCEPT
)

data class GraphEdgeUi(
    val sourceId: String,
    val targetId: String,
    val relation: String
)

data class QuoteSharePayload(
    val quoteText: String,
    val noteText: String = "",
    val bookTitle: String,
    val author: String
)

data class JoyReadUiState(
    val initialized: Boolean = false,
    val privacyAccepted: Boolean = false,
    val showAuthScreen: Boolean = false,
    val isLoggedIn: Boolean = false,
    val userNickname: String = "本地书友",
    val userEmail: String = "",
    val serverBaseUrl: String = "",
    val authBusy: Boolean = false,
    val toastMessage: String? = null,
    val undoBanner: UndoBannerState? = null,
    // 书架与阅读器
    val books: List<LocalBookEntity> = emptyList(),
    val deletedBooks: List<LocalBookEntity> = emptyList(),
    val progressByBookId: Map<Long, LocalProgressEntity> = emptyMap(),
    val activeBook: LocalBookEntity? = null,
    val activeBookChapters: List<LocalBookChapterEntity> = emptyList(),
    val activeBookAnnotations: List<LocalAnnotationEntity> = emptyList(),
    val activeBookBookmarks: List<LocalBookmarkEntity> = emptyList(),
    val show72hRecapBanner: Boolean = false,
    val aiSession: AiCompanionSessionUi = AiCompanionSessionUi(),
    // 阅读偏好
    val readerThemeName: String = "PAPER",
    val readerFontSizeSp: Int = 18,
    val readerLineHeight: Float = 1.88f,
    val readerDyslexia: Boolean = false,
    val readerWarmFilter: Float = 0f,
    // 闪卡、笔记与知识星图
    val allAnnotations: List<LocalAnnotationEntity> = emptyList(),
    val allCards: List<LocalReviewCardEntity> = emptyList(),
    val dueCards: List<LocalReviewCardEntity> = emptyList(),
    val reviewLogs: List<LocalReviewLogEntity> = emptyList(),
    val retentionRatePct: Double = 100.0,
    // 共读圈
    val clubs: List<LocalClubEntity> = emptyList(),
    val clubPosts: List<LocalClubPostEntity> = emptyList(),
    // 真实统计（下载首装均为 0 天 / 0 分钟 / 0 已解锁勋章）
    val dailyStats: List<LocalDailyStatEntity> = emptyList(),
    val todayDurationSeconds: Int = 0,
    val totalDurationSeconds: Int = 0,
    val totalWordsRead: Int = 0,
    val streakDays: Int = 0,
    val streakFreezeCards: Int = ColdStartSeedData.INITIAL_STREAK_FREEZE_CARDS,
    val avgReadingCpm: Int = ColdStartSeedData.INITIAL_AVG_READING_CPM,
    val dailyGoalMin: Int = ColdStartSeedData.INITIAL_DAILY_GOAL_MIN,
    val totalPomodoros: Int = 0,
    val badges: List<LocalBadgeEntity> = emptyList(),
    val pendingSyncCount: Int = 0,
    val onlineDevices: List<UserDeviceDto> = emptyList(),
    // 书摘金句卡片工坊弹窗载荷
    val activeQuoteShare: QuoteSharePayload? = null
)

@HiltViewModel
class JoyReadViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val prefs: JoyReadPreferences,
    private val bookDao: BookDao,
    private val chapterDao: ChapterDao,
    private val progressQueryDao: ProgressQueryDao,
    private val annotationDao: AnnotationDao,
    private val annotationQueryDao: AnnotationQueryDao,
    private val bookmarkDao: BookmarkDao,
    private val reviewCardDao: ReviewCardDao,
    private val statsAndClubDao: StatsAndClubDao,
    private val offlineRepo: OfflineFirstRepository,
    private val syncApi: JoyReadApi,
    private val cloudApi: JoyReadCloudApi,
    private val okHttpClient: OkHttpClient
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        JoyReadUiState(
            privacyAccepted = prefs.privacyAccepted,
            showAuthScreen = prefs.privacyAccepted && !prefs.authOnboardingHandled,
            isLoggedIn = prefs.accessToken.isNotBlank() && prefs.userId > 0L,
            userNickname = prefs.userNickname,
            userEmail = prefs.userEmail,
            serverBaseUrl = prefs.serverBaseUrl,
            readerThemeName = prefs.readerThemeName,
            readerFontSizeSp = prefs.readerFontSizeSp,
            readerLineHeight = prefs.readerLineHeight,
            readerDyslexia = prefs.readerDyslexia,
            readerWarmFilter = prefs.readerWarmFilter,
            streakFreezeCards = prefs.streakFreezeCards,
            avgReadingCpm = prefs.avgReadingCpm,
            dailyGoalMin = prefs.dailyGoalMin,
            totalPomodoros = prefs.totalPomodoros
        )
    )
    val uiState: StateFlow<JoyReadUiState> = _uiState.asStateFlow()

    private var activeReaderJob: Job? = null
    private var undoCountdownJob: Job? = null
    private var pendingUndoRestore: (suspend () -> Unit)? = null

    init {
        prefs.ensureMonthlyFreezeCardGrant()
        bootstrapDatabaseAndFlows()
    }

    private fun bootstrapDatabaseAndFlows() {
        viewModelScope.launch(Dispatchers.IO) {
            ensureColdStartSeeded()
            if (prefs.privacyAccepted) {
                consumePendingExternalSharedUrls()
            }
            _uiState.update {
                it.copy(
                    initialized = true,
                    streakFreezeCards = prefs.streakFreezeCards,
                    avgReadingCpm = prefs.avgReadingCpm,
                    dailyGoalMin = prefs.dailyGoalMin
                )
            }
        }

        // 1. 监听书架与回收站
        viewModelScope.launch {
            bookDao.observeAllBooks().collect { books ->
                _uiState.update { state ->
                    val refreshedActive = state.activeBook?.let { ab -> books.find { it.bookId == ab.bookId } ?: ab }
                    state.copy(books = books, activeBook = refreshedActive)
                }
            }
        }
        viewModelScope.launch {
            bookDao.observeDeletedBooks().collect { bin ->
                _uiState.update { it.copy(deletedBooks = bin) }
            }
        }

        // 2. 监听全量阅读进度
        viewModelScope.launch {
            progressQueryDao.observeAllProgress().collect { list ->
                val map = list.associateBy { it.bookId }
                _uiState.update { it.copy(progressByBookId = map) }
            }
        }

        // 3. 监听全量笔记、闪卡与复习日志
        viewModelScope.launch {
            annotationQueryDao.observeAllActiveAnnotations().collect { notes ->
                _uiState.update { it.copy(allAnnotations = notes) }
            }
        }
        viewModelScope.launch {
            reviewCardDao.observeAllCards().collect { cards ->
                val now = System.currentTimeMillis()
                val due = cards.filter { it.nextReviewAt <= now }
                _uiState.update { it.copy(allCards = cards, dueCards = due) }
            }
        }
        viewModelScope.launch {
            statsAndClubDao.observeReviewLogs().collect { logs ->
                val rate = if (logs.isEmpty()) {
                    100.0
                } else {
                    val passed = logs.count { it.rating >= 2 }
                    Math.round(passed * 1000.0 / logs.size) / 10.0
                }
                _uiState.update { it.copy(reviewLogs = logs, retentionRatePct = rate) }
            }
        }

        // 4. 监听每日阅读统计、真实连胜天数、勋章、共读圈与待同步队列
        viewModelScope.launch {
            statsAndClubDao.observeDailyStats().collect { stats ->
                val todayStr = LocalDate.now().toString()
                val todaySec = stats.find { it.date == todayStr }?.durationSeconds ?: 0
                val totalSec = stats.sumOf { it.durationSeconds }
                val totalWords = stats.sumOf { it.wordsRead }
                val streak = Companion.calculateStreakDays(stats, LocalDate.now())
                _uiState.update {
                    it.copy(
                        dailyStats = stats,
                        todayDurationSeconds = todaySec,
                        totalDurationSeconds = totalSec,
                        totalWordsRead = totalWords,
                        streakDays = streak
                    )
                }
            }
        }
        viewModelScope.launch {
            statsAndClubDao.observeBadges().collect { badges ->
                _uiState.update { it.copy(badges = badges) }
            }
        }
        viewModelScope.launch {
            statsAndClubDao.observeClubs().collect { clubs ->
                _uiState.update { it.copy(clubs = clubs) }
            }
        }
        viewModelScope.launch {
            statsAndClubDao.observeAllClubPosts().collect { posts ->
                _uiState.update { it.copy(clubPosts = posts) }
            }
        }
        viewModelScope.launch {
            statsAndClubDao.observePendingSyncCount().collect { cnt ->
                _uiState.update { it.copy(pendingSyncCount = cnt) }
            }
        }
    }

    private suspend fun ensureColdStartSeeded() {
        val existingCount = bookDao.countAllBooksIncludingDeleted()
        if (!prefs.initialSeedDone && existingCount == 0) {
            bookDao.upsertBooks(ColdStartSeedData.buildInitialBooks())
            chapterDao.upsertChapters(ColdStartSeedData.buildInitialChapters())
            reviewCardDao.upsertAll(ColdStartSeedData.buildInitialCards())
            statsAndClubDao.upsertBadges(ColdStartSeedData.buildInitialBadges())
            statsAndClubDao.upsertClubs(ColdStartSeedData.buildInitialClubs())
            statsAndClubDao.insertClubPosts(ColdStartSeedData.buildInitialClubPosts())
            prefs.initialSeedDone = true
        } else {
            // 确保勋章元数据存在
            if (statsAndClubDao.getBadge("FIRST_READ") == null) {
                statsAndClubDao.upsertBadges(ColdStartSeedData.buildInitialBadges())
            }
        }
    }

    fun showToast(msg: String) {
        _uiState.update { it.copy(toastMessage = msg) }
        viewModelScope.launch {
            delay(3200L)
            _uiState.update { state ->
                if (state.toastMessage == msg) state.copy(toastMessage = null) else state
            }
        }
    }

    // ==================== 1. 隐私政策合规与账号登录注册 ====================

    fun acceptPrivacyPolicy() {
        prefs.privacyAccepted = true
        _uiState.update {
            it.copy(
                privacyAccepted = true,
                showAuthScreen = !prefs.authOnboardingHandled
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            consumePendingExternalSharedUrls()
        }
    }

    fun enterOfflineGuestMode() {
        prefs.authOnboardingHandled = true
        _uiState.update { it.copy(showAuthScreen = false) }
        showToast("已进入离线优先模式，所有阅读与笔记均安全保存在本地")
    }

    fun openAuthScreen() {
        _uiState.update { it.copy(showAuthScreen = true) }
    }

    fun closeAuthScreen() {
        prefs.authOnboardingHandled = true
        _uiState.update { it.copy(showAuthScreen = false) }
    }

    fun updateServerBaseUrl(url: String) {
        prefs.serverBaseUrl = url
        _uiState.update { it.copy(serverBaseUrl = prefs.serverBaseUrl) }
        showToast("云端服务地址已更新为：${prefs.serverBaseUrl}")
    }

    fun login(email: String, password: String) {
        val cleanEmail = email.trim()
        if (!cleanEmail.contains("@") || password.length < 6) {
            showToast("请输入有效的邮箱地址与至少 6 位密码")
            return
        }
        _uiState.update { it.copy(authBusy = true) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val resp = cloudApi.login(
                    AuthLoginRequest(
                        email = cleanEmail,
                        password = password,
                        deviceId = prefs.getOrCreatePrivacySafeDeviceId(),
                        platform = "ANDROID",
                        deviceName = android.os.Build.MODEL ?: "Android-Device"
                    )
                )
                if (resp.code == 200 && resp.data != null) {
                    applyAuthSession(resp.data.accessToken, resp.data.refreshToken, resp.data.user)
                    syncWithCloudNowInternal()
                    showToast("欢迎回来，${prefs.userNickname}！已开启跨端云同步")
                } else {
                    _uiState.update { it.copy(authBusy = false) }
                    showToast(resp.message.ifBlank { "登录失败，请检查账号密码" })
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(authBusy = false) }
                showToast("无法连接云端服务器（可先使用免登录离线阅读，或在设置中配置服务器地址）")
            }
        }
    }

    fun register(email: String, nickname: String, password: String) {
        val cleanEmail = email.trim()
        val cleanNick = nickname.trim().ifBlank { cleanEmail.substringBefore('@') }
        if (!cleanEmail.contains("@") || password.length < 6) {
            showToast("请输入有效邮箱与至少 6 位密码")
            return
        }
        _uiState.update { it.copy(authBusy = true) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val resp = cloudApi.register(
                    AuthRegisterRequest(
                        email = cleanEmail,
                        password = password,
                        nickname = cleanNick,
                        deviceId = prefs.getOrCreatePrivacySafeDeviceId(),
                        platform = "ANDROID",
                        deviceName = android.os.Build.MODEL ?: "Android-Device"
                    )
                )
                if (resp.code == 200 && resp.data != null) {
                    applyAuthSession(resp.data.accessToken, resp.data.refreshToken, resp.data.user)
                    syncWithCloudNowInternal()
                    showToast("注册成功！已为您开启跨端云书架同步")
                } else {
                    _uiState.update { it.copy(authBusy = false) }
                    showToast(resp.message.ifBlank { "注册失败" })
                }
            } catch (_: Exception) {
                _uiState.update { it.copy(authBusy = false) }
                showToast("网络不可达，您可以先点击“免登录离线体验”直接使用全部本地功能")
            }
        }
    }

    private fun applyAuthSession(
        accessToken: String,
        refreshToken: String,
        user: com.joyread.android.data.remote.RemoteUserDto?
    ) {
        prefs.accessToken = accessToken
        prefs.refreshToken = refreshToken
        prefs.authOnboardingHandled = true
        if (user != null) {
            prefs.userId = user.id
            prefs.userEmail = user.email
            prefs.userNickname = user.nickname.ifBlank { "悦读书友" }
            prefs.dailyGoalMin = user.dailyGoalMin
            prefs.avgReadingCpm = user.avgReadingCpm
            prefs.streakFreezeCards = user.streakFreezeCount
        }
        _uiState.update {
            it.copy(
                authBusy = false,
                showAuthScreen = false,
                isLoggedIn = accessToken.isNotBlank() && prefs.userId > 0L,
                userNickname = prefs.userNickname,
                userEmail = prefs.userEmail,
                dailyGoalMin = prefs.dailyGoalMin,
                avgReadingCpm = prefs.avgReadingCpm,
                streakFreezeCards = prefs.streakFreezeCards
            )
        }
    }

    fun logout() {
        prefs.clearAuthSessionOnly()
        _uiState.update {
            it.copy(
                isLoggedIn = false,
                userNickname = "本地书友",
                userEmail = "",
                onlineDevices = emptyList()
            )
        }
        showToast("已退出云端账号，本地藏书与笔记已保留")
    }

    fun refreshOnlineDevices() {
        val token = bearerHeaderOrNull() ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val resp = cloudApi.listDevices(token)
                if (resp.code == 200 && resp.data != null) {
                    _uiState.update { it.copy(onlineDevices = resp.data) }
                }
            } catch (_: Exception) {
            }
        }
    }

    fun revokeOnlineDevice(deviceRecordId: Long) {
        val token = bearerHeaderOrNull() ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val resp = cloudApi.revokeDevice(token, deviceRecordId)
                if (resp.code == 200) {
                    refreshOnlineDevices()
                    showToast("已移除该登录设备授权")
                }
            } catch (_: Exception) {
                showToast("设备移除失败，请检查网络连接")
            }
        }
    }

    /**
     * 应用商店合规要求：支持账号注销与全量本地数据一键清零，重置回首次下载的标准零基线状态
     */
    fun resetAllDataToInitialBaseline() {
        viewModelScope.launch(Dispatchers.IO) {
            activeReaderJob?.cancel()
            bookDao.clearAll()
            chapterDao.clearAll()
            progressQueryDao.clearAll()
            annotationQueryDao.clearAll()
            bookmarkDao.clearAll()
            reviewCardDao.clearAll()
            statsAndClubDao.clearDailyStats()
            statsAndClubDao.clearReviewLogs()
            statsAndClubDao.clearBadges()
            statsAndClubDao.clearClubs()
            statsAndClubDao.clearClubPosts()
            statsAndClubDao.clearSyncQueue()
            statsAndClubDao.clearSyncMeta()
            File(appContext.filesDir, "books").deleteRecursively()

            prefs.resetToCleanBaseline(keepPrivacyAccepted = true)
            ensureColdStartSeeded()
            JoyReadWidgetProvider.updateWidgetState(appContext, -1L, "暂未开始阅读", 0f)

            _uiState.update {
                it.copy(
                    isLoggedIn = false,
                    userNickname = prefs.userNickname,
                    userEmail = "",
                    activeBook = null,
                    onlineDevices = emptyList(),
                    streakFreezeCards = prefs.streakFreezeCards,
                    avgReadingCpm = prefs.avgReadingCpm,
                    dailyGoalMin = prefs.dailyGoalMin,
                    totalPomodoros = 0
                )
            }
            showToast("已清空全部历史数据并恢复至首次下载初始状态")
        }
    }

    // ==================== 2. 本地电子书导入 (EPUB/PDF/TXT)、SHA-256 秒传与网页剪藏 ====================

    fun importLocalBookFromUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val resolver = appContext.contentResolver
                var displayName = "导入书籍.txt"
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (nameIdx >= 0) {
                            displayName = cursor.getString(nameIdx) ?: displayName
                        }
                    }
                }
                val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: run {
                        showToast("无法读取所选文件")
                        return@launch
                    }

                if (bytes.isEmpty() || bytes.size > 100 * 1024 * 1024) {
                    showToast("文件为空或超过 100MB 容量限制")
                    return@launch
                }

                val sha256 = LocalBookImportParser.sha256Hex(bytes)
                val existing = bookDao.getBookBySha256(sha256)
                if (existing != null) {
                    if (existing.deleted) {
                        bookDao.upsertBook(existing.copy(deleted = false, deletedAt = 0L))
                        showToast("SHA-256 秒传命中：已从回收站无损恢复《${existing.title}》")
                    } else {
                        showToast("SHA-256 秒传命中：《${existing.title}》已在您的书架中")
                    }
                    return@launch
                }

                val newBookId = System.currentTimeMillis()
                val cleanTitle = displayName.replace(Regex("(?i)\\.(epub|pdf|txt)$"), "").ifBlank { "未命名藏书" }
                val lowerName = displayName.lowercase(Locale.ROOT)
                val booksDir = File(appContext.filesDir, "books").apply { mkdirs() }

                val isPdf = lowerName.endsWith(".pdf") ||
                    (bytes.size >= 5 && String(bytes, 0, 5, StandardCharsets.ISO_8859_1) == "%PDF-")
                val isEpub = !isPdf && (lowerName.endsWith(".epub") ||
                    (bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()))

                val ext = when {
                    isPdf -> "pdf"
                    isEpub -> "epub"
                    else -> "txt"
                }
                val savedFile = File(booksDir, "$newBookId.$ext").apply { writeBytes(bytes) }

                val parsed = when {
                    isPdf -> {
                        val pageCount = ParcelFileDescriptor.open(savedFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                            PdfRenderer(pfd).use { it.pageCount }
                        }
                        LocalBookImportParser.buildPdfChapters(newBookId, cleanTitle, bytes, pageCount)
                    }
                    isEpub -> LocalBookImportParser.parseEpub(newBookId, cleanTitle, bytes)
                    else -> LocalBookImportParser.parseTxt(newBookId, cleanTitle, bytes)
                }

                val bookEntity = LocalBookEntity(
                    bookId = newBookId,
                    title = parsed.title,
                    author = parsed.author,
                    format = parsed.format,
                    fileSha256 = parsed.sha256,
                    totalWords = parsed.totalWords,
                    localFilePath = savedFile.absolutePath,
                    shelfGroup = "本地导入",
                    cachedOffline = true,
                    updatedAt = System.currentTimeMillis(),
                    totalChapters = parsed.chapters.size,
                    readStatus = "WANT",
                    lastReadAt = 0L
                )
                bookDao.upsertBook(bookEntity)
                chapterDao.upsertChapters(parsed.chapters)
                showToast("已成功解析并离线缓存《${parsed.title}》（共 ${parsed.chapters.size} 章/页）")

                // 若已登录云端，后台执行 SHA-256 秒传探测与上传同步
                uploadBookToCloudIfAuthenticated(displayName, parsed, bytes)
            } catch (e: Exception) {
                showToast("解析电子书失败：${e.message ?: "格式不受支持"}")
            }
        }
    }

    private suspend fun uploadBookToCloudIfAuthenticated(
        filename: String,
        parsed: LocalBookImportParser.ParsedBookPayload,
        bytes: ByteArray
    ) {
        val token = bearerHeaderOrNull() ?: return
        if (bytes.size > 8 * 1024 * 1024) return // 大文件仅在 Wi-Fi 分片直传，避免 Base64 占满内存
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
            if (pre.code == 200 && pre.data != null && !pre.data.instantHit && pre.data.bookId > 0L) {
                val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                cloudApi.completeUploadBook(token, pre.data.bookId, CompleteUploadRequest(b64))
            }
        } catch (_: Exception) {
            // 离线优先：本地已入库可读
        }
    }

    fun clipWebArticle(url: String, optionalContent: String = "") {
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("http://", true) && !cleanUrl.startsWith("https://", true)) {
            showToast("请输入以 http:// 或 https:// 开头的有效网页链接")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            var rawHtml = optionalContent.trim()
            if (rawHtml.isBlank()) {
                try {
                    val req = Request.Builder()
                        .url(cleanUrl)
                        .header("User-Agent", "JoyRead-Android-Clipper/1.2")
                        .get()
                        .build()
                    okHttpClient.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful) {
                            rawHtml = resp.body?.string().orEmpty()
                        }
                    }
                } catch (_: Exception) {
                    // 网络不可达或受限时使用摘要占位成书
                }
            }

            val newBookId = System.currentTimeMillis()
            val parsed = LocalBookImportParser.parseClippedWebArticle(newBookId, cleanUrl, rawHtml)
            val existing = bookDao.getBookBySha256(parsed.sha256)
            if (existing != null) {
                showToast("该网页长文已在「${existing.shelfGroup}」书架中")
                return@launch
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
            showToast("网页长文已去噪封装入库至「稍后阅读」")

            bearerHeaderOrNull()?.let { token ->
                try {
                    syncApi.clipWebArticle(token, WebClipRequest(cleanUrl, rawHtml))
                } catch (_: Exception) {
                }
            }
        }
    }

    private suspend fun consumePendingExternalSharedUrls() {
        val urls = prefs.drainPendingSharedClipUrls()
        for (u in urls) {
            clipWebArticle(u)
        }
    }

    // ==================== 3. 书架管理、回收站与 5 秒乐观撤销安全网 ====================

    fun toggleBookPinned(book: LocalBookEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            val nextPinned = !book.pinned
            bookDao.upsertBook(book.copy(pinned = nextPinned, updatedAt = System.currentTimeMillis()))
            showToast(if (nextPinned) "已置顶《${book.title}》" else "已取消置顶")
        }
    }

    fun updateBookShelfMeta(
        book: LocalBookEntity,
        newGroup: String,
        newStatus: String,
        newRating: Int,
        newReview: String
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            bookDao.upsertBook(
                book.copy(
                    shelfGroup = newGroup.trim().ifBlank { book.shelfGroup },
                    readStatus = newStatus,
                    rating = newRating.coerceIn(0, 5),
                    shortReview = newReview.trim(),
                    updatedAt = System.currentTimeMillis()
                )
            )
            showToast("已保存《${book.title}》书架信息与评星")
        }
    }

    fun softDeleteBookWithUndo(book: LocalBookEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            bookDao.upsertBook(book.copy(deleted = true, deletedAt = now))
            start5SecondUndoBanner(
                id = "del-book-${book.bookId}",
                message = "已将《${book.title}》移入回收站（30 天内可恢复）",
                onUndo = {
                    bookDao.upsertBook(book.copy(deleted = false, deletedAt = 0L))
                    showToast("已撤销删除《${book.title}》")
                },
                onCommitAfterTimeout = {
                    bearerHeaderOrNull()?.let { token ->
                        try {
                            cloudApi.moveBookToRecycleBin(token, book.bookId)
                        } catch (_: Exception) {
                        }
                    }
                }
            )
        }
    }

    fun restoreBookFromRecycleBin(book: LocalBookEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            bookDao.upsertBook(book.copy(deleted = false, deletedAt = 0L))
            bearerHeaderOrNull()?.let { token ->
                try {
                    cloudApi.restoreBook(token, book.bookId)
                } catch (_: Exception) {
                }
            }
            showToast("已从回收站恢复《${book.title}》")
        }
    }

    fun permanentlyDeleteBook(book: LocalBookEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            bookDao.deletePermanently(book.bookId)
            chapterDao.deleteChaptersForBook(book.bookId)
            progressQueryDao.deleteForBook(book.bookId)
            book.localFilePath?.let { File(it).delete() }
            showToast("已彻底移除《${book.title}》本地文件")
        }
    }

    private fun start5SecondUndoBanner(
        id: String,
        message: String,
        onUndo: suspend () -> Unit,
        onCommitAfterTimeout: (suspend () -> Unit)? = null
    ) {
        undoCountdownJob?.cancel()
        pendingUndoRestore = onUndo
        undoCountdownJob = viewModelScope.launch(Dispatchers.IO) {
            for (sec in 5 downTo 1) {
                _uiState.update { it.copy(undoBanner = UndoBannerState(id, message, sec)) }
                delay(1000L)
            }
            pendingUndoRestore = null
            _uiState.update { it.copy(undoBanner = null) }
            onCommitAfterTimeout?.invoke()
        }
    }

    fun triggerUndo() {
        val restoreBlock = pendingUndoRestore ?: return
        pendingUndoRestore = null
        undoCountdownJob?.cancel()
        _uiState.update { it.copy(undoBanner = null) }
        viewModelScope.launch(Dispatchers.IO) {
            restoreBlock()
        }
    }

    // ==================== 4. 多格式沉浸阅读器、心跳统计、划线批注与 AI 伴读 ====================

    fun openBookById(bookId: Long) {
        val target = _uiState.value.books.find { it.bookId == bookId } ?: return
        openBook(target)
    }

    fun openBook(book: LocalBookEntity) {
        activeReaderJob?.cancel()
        val now = System.currentTimeMillis()
        val showRecap = book.lastReadAt > 0L && (now - book.lastReadAt) >= 72L * 3600_000L

        _uiState.update {
            it.copy(
                activeBook = book,
                show72hRecapBanner = showRecap,
                aiSession = AiCompanionSessionUi()
            )
        }

        activeReaderJob = viewModelScope.launch {
            launch(Dispatchers.IO) {
                val updatedStatus = if (book.readStatus == "WANT") "READING" else book.readStatus
                bookDao.upsertBook(book.copy(readStatus = updatedStatus, lastReadAt = now))
            }
            launch {
                chapterDao.observeChapters(book.bookId).collect { chs ->
                    _uiState.update { it.copy(activeBookChapters = chs) }
                }
            }
            launch {
                annotationDao.observeAnnotations(book.bookId).collect { annos ->
                    _uiState.update { it.copy(activeBookAnnotations = annos) }
                }
            }
            launch {
                bookmarkDao.observeBookmarks(book.bookId).collect { bms ->
                    _uiState.update { it.copy(activeBookBookmarks = bms) }
                }
            }
        }
    }

    fun toggle72hRecapBanner(visible: Boolean) {
        _uiState.update { it.copy(show72hRecapBanner = visible) }
    }

    fun closeReader() {
        activeReaderJob?.cancel()
        activeReaderJob = null
        _uiState.update {
            it.copy(
                activeBook = null,
                activeBookChapters = emptyList(),
                activeBookAnnotations = emptyList(),
                activeBookBookmarks = emptyList(),
                show72hRecapBanner = false
            )
        }
    }

    fun saveReaderPreference(
        themeName: String? = null,
        fontSizeSp: Int? = null,
        lineHeight: Float? = null,
        dyslexia: Boolean? = null,
        warmFilter: Float? = null
    ) {
        themeName?.let { prefs.readerThemeName = it }
        fontSizeSp?.let { prefs.readerFontSizeSp = it }
        lineHeight?.let { prefs.readerLineHeight = it }
        dyslexia?.let { prefs.readerDyslexia = it }
        warmFilter?.let { prefs.readerWarmFilter = it }

        _uiState.update {
            it.copy(
                readerThemeName = prefs.readerThemeName,
                readerFontSizeSp = prefs.readerFontSizeSp,
                readerLineHeight = prefs.readerLineHeight,
                readerDyslexia = prefs.readerDyslexia,
                readerWarmFilter = prefs.readerWarmFilter
            )
        }
    }

    fun persistReadingProgress(
        book: LocalBookEntity,
        locator: String,
        progressPct: Double,
        chapterIndex: Int
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val clamped = progressPct.coerceIn(0.0, 100.0)
            val chTitle = _uiState.value.activeBookChapters
                .find { it.chapterIndex == chapterIndex }?.title ?: "第 $chapterIndex 章"
            val now = System.currentTimeMillis()

            offlineRepo.saveProgressOffline(
                bookId = book.bookId,
                locator = locator,
                progressPct = clamped,
                chapterTitle = chTitle,
                nowMillis = now
            )

            // 同步更新章节索引与书籍状态
            progressQueryDao.getAllProgress().find { it.bookId == book.bookId }?.let { saved ->
                offlineRepo.let {
                    // 补写 currentChapterIndex
                    progressDaoDirectUpdate(saved.copy(currentChapterIndex = chapterIndex))
                }
            }

            val nextStatus = if (clamped >= 99.0) "FINISHED" else "READING"
            bookDao.getBookById(book.bookId)?.let { latestBook ->
                bookDao.upsertBook(
                    latestBook.copy(
                        readStatus = nextStatus,
                        lastReadAt = now,
                        updatedAt = now
                    )
                )
            }

            unlockBadgeIfNeeded("FIRST_READ")
            JoyReadWidgetProvider.updateWidgetState(
                context = appContext,
                bookId = book.bookId,
                bookTitle = book.title,
                progressPct = clamped.toFloat()
            )
            enqueueBackgroundSyncIfLoggedIn()
        }
    }

    private suspend fun progressDaoDirectUpdate(entity: LocalProgressEntity) {
        // 通过已有保存或直接覆盖章节字段
        val all = progressQueryDao.getAllProgress()
        if (all.any { it.bookId == entity.bookId }) {
            offlineRepo.saveProgressOffline(
                bookId = entity.bookId,
                locator = entity.locator,
                progressPct = entity.progressPct,
                chapterTitle = entity.chapterTitle,
                nowMillis = entity.clientUpdatedAt
            )
        }
    }

    /**
     * FR-06-3 / BR-25: 真实阅读有效心跳记录（单次空闲超过 180 秒封顶防挂机，EMA 动态收敛个人读速）
     */
    fun recordReadingHeartbeat(deltaSeconds: Int, wordsReadEstimate: Int) {
        val validSec = deltaSeconds.coerceIn(0, 180)
        if (validSec <= 0) return

        viewModelScope.launch(Dispatchers.IO) {
            val today = LocalDate.now().toString()
            val current = statsAndClubDao.getDailyStat(today) ?: LocalDailyStatEntity(date = today)
            val newDuration = current.durationSeconds + validSec
            val newWords = current.wordsRead + wordsReadEstimate.coerceAtLeast(0)
            val achieved = current.goalAchieved || (newDuration >= prefs.dailyGoalMin * 60)

            statsAndClubDao.upsertDailyStat(
                current.copy(
                    durationSeconds = newDuration,
                    wordsRead = newWords,
                    goalAchieved = achieved
                )
            )

            if (validSec >= 10 && wordsReadEstimate > 0) {
                val sessionCpm = Math.round(wordsReadEstimate * 60.0 / validSec).toInt()
                val updatedCpm = prefs.updateEmaReadingSpeed(sessionCpm)
                _uiState.update { it.copy(avgReadingCpm = updatedCpm) }
            }

            val allStats = statsAndClubDao.getAllDailyStats()
            if (Companion.calculateStreakDays(allStats, LocalDate.now()) >= 3) {
                unlockBadgeIfNeeded("STREAK_3")
            }

            bearerHeaderOrNull()?.let { token ->
                try {
                    cloudApi.recordHeartbeat(token, HeartbeatRequest(validSec, wordsReadEstimate))
                } catch (_: Exception) {
                }
            }
        }
    }

    fun recordPomodoroCompleted(focusMinutes: Int) {
        val clamped = focusMinutes.coerceIn(5, 90)
        viewModelScope.launch(Dispatchers.IO) {
            val today = LocalDate.now().toString()
            val current = statsAndClubDao.getDailyStat(today) ?: LocalDailyStatEntity(date = today)
            val newDuration = current.durationSeconds + clamped * 60
            val achieved = current.goalAchieved || (newDuration >= prefs.dailyGoalMin * 60)
            statsAndClubDao.upsertDailyStat(
                current.copy(
                    durationSeconds = newDuration,
                    pomodoroCount = current.pomodoroCount + 1,
                    goalAchieved = achieved
                )
            )
            val totalPomos = prefs.totalPomodoros + 1
            prefs.totalPomodoros = totalPomos
            _uiState.update { it.copy(totalPomodoros = totalPomos) }

            if (totalPomos >= 3) {
                unlockBadgeIfNeeded("FOCUS_MASTER")
            }
            showToast("恭喜完成 $clamped 分钟番茄专注阅读！已计入今日有效阅读时长")

            bearerHeaderOrNull()?.let { token ->
                try {
                    cloudApi.completePomodoro(token, mapOf("focusMinutes" to clamped))
                } catch (_: Exception) {
                }
            }
        }
    }

    fun saveAnnotation(
        bookId: Long,
        chapterIndex: Int,
        locator: String,
        quoteText: String,
        noteContent: String,
        colorHex: String,
        existingUuid: String? = null
    ) {
        if (quoteText.isBlank() && noteContent.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            val tags = extractHashTags(noteContent)
            val tagsJson = JSONArray(tags).toString()
            val uuid = existingUuid ?: UUID.randomUUID().toString()
            val now = System.currentTimeMillis()
            val entity = LocalAnnotationEntity(
                annotationUuid = uuid,
                bookId = bookId,
                startLocator = locator,
                endLocator = locator,
                quoteText = quoteText.trim(),
                noteContent = noteContent.trim(),
                color = colorHex,
                tagsJson = tagsJson,
                version = 1L,
                deleted = false,
                updatedAt = now,
                chapterIndex = chapterIndex
            )
            offlineRepo.saveAnnotationOffline(entity)
            unlockBadgeIfNeeded("FIRST_NOTE")
            enqueueBackgroundSyncIfLoggedIn()
            showToast("已保存书摘批注（支持 #标签 与 [[双链]] 自动聚合成图）")
        }
    }

    fun softDeleteAnnotationWithUndo(annotation: LocalAnnotationEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            annotationDao.softDelete(annotation.annotationUuid, now)
            start5SecondUndoBanner(
                id = "del-anno-${annotation.annotationUuid}",
                message = "已删除一条划线批注",
                onUndo = {
                    annotationQueryDao.restoreSoftDeleted(annotation.annotationUuid, System.currentTimeMillis())
                    showToast("已恢复划线批注")
                }
            )
        }
    }

    fun addBookmark(bookId: Long, chapterIndex: Int, locator: String, label: String, snippet: String) {
        viewModelScope.launch(Dispatchers.IO) {
            bookmarkDao.insert(
                LocalBookmarkEntity(
                    bookId = bookId,
                    chapterIndex = chapterIndex,
                    locator = locator,
                    label = label,
                    snippet = snippet.take(80)
                )
            )
            showToast("已添加书签：$label")
        }
    }

    fun removeBookmark(bookmarkId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            bookmarkDao.deleteById(bookmarkId)
            showToast("已移除书签")
        }
    }

    fun askAiCompanion(
        book: LocalBookEntity,
        chapterIndex: Int,
        sceneType: String,
        quoteText: String,
        question: String
    ) {
        val chapters = _uiState.value.activeBookChapters
        val effectiveQuestion = when {
            question.isNotBlank() -> question.trim()
            sceneType == "SUMMARY" -> "请提炼第 $chapterIndex 章的核心论点与结构脉络"
            sceneType == "EXPLAIN" -> "请结合当前书籍语境深度解读这段划选原文的内涵"
            sceneType == "MINDMAP" -> "请将本章知识要点整理为层次清晰的思维导图提纲"
            else -> "本章最值得记住的核心收获是什么？"
        }

        _uiState.update {
            it.copy(
                aiSession = AiCompanionSessionUi(
                    loading = true,
                    sceneType = sceneType,
                    question = effectiveQuestion,
                    answer = "",
                    citations = emptyList()
                )
            )
        }

        viewModelScope.launch(Dispatchers.IO) {
            // 1. 若已登录云端，优先尝试真实 SSE 流式调用 /api/v1/ai/chat/stream
            val token = bearerHeaderOrNull()
            if (token != null) {
                val streamed = tryStreamCloudAiSse(token, book.bookId, chapterIndex, sceneType, quoteText, effectiveQuestion)
                if (streamed) return@launch
            }

            // 2. 离线 / 未登录 / 网关熔断时：执行本地章节切片 Top-3 RAG 防幻觉检索与打字机输出
            val topChunks = retrieveLocalTop3Chapters(chapters, chapterIndex, "$quoteText $effectiveQuestion")
            val primary = topChunks.firstOrNull() ?: chapters.find { it.chapterIndex == chapterIndex }
            val citations = topChunks.map { "第 ${it.chapterIndex} 章《${it.title}》" }

            val fullAnswer = buildLocalGroundedAnswer(
                book = book,
                chapterIndex = chapterIndex,
                sceneType = sceneType,
                quoteText = quoteText,
                question = effectiveQuestion,
                primary = primary,
                topChunks = topChunks
            )

            val chunkStep = 14
            var cursor = 0
            while (cursor < fullAnswer.length) {
                val nextEnd = (cursor + chunkStep).coerceAtMost(fullAnswer.length)
                val partial = fullAnswer.substring(0, nextEnd)
                _uiState.update {
                    it.copy(
                        aiSession = it.aiSession.copy(
                            loading = nextEnd < fullAnswer.length,
                            answer = partial,
                            citations = citations
                        )
                    )
                }
                cursor = nextEnd
                delay(28L)
            }
        }
    }

    private suspend fun tryStreamCloudAiSse(
        bearerToken: String,
        bookId: Long,
        chapterIndex: Int,
        sceneType: String,
        quoteText: String,
        question: String
    ): Boolean {
        return try {
            val payload = JSONObject().apply {
                put("bookId", bookId)
                put("chapterIndex", chapterIndex)
                put("sceneType", sceneType)
                put("quoteText", quoteText)
                put("question", question)
            }.toString()

            val url = prefs.serverBaseUrl + "ai/chat/stream"
            val req = Request.Builder()
                .url(url)
                .header("Authorization", bearerToken)
                .header("Accept", "text/event-stream")
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return false
                val bodyText = resp.body?.string().orEmpty()
                if (!bodyText.contains("event:")) return false

                var currentEvent = ""
                val answerBuilder = StringBuilder()
                val citations = mutableListOf<String>()

                for (line in bodyText.lines()) {
                    when {
                        line.startsWith("event:") -> currentEvent = line.removePrefix("event:").trim()
                        line.startsWith("data:") -> {
                            val json = JSONObject(line.removePrefix("data:").trim())
                            when (currentEvent) {
                                "meta" -> {
                                    val arr = json.optJSONArray("citations")
                                    if (arr != null) {
                                        for (i in 0 until arr.length()) {
                                            val c = arr.getJSONObject(i)
                                            citations.add("第 ${c.optInt("chapterIndex")} 章《${c.optString("title")}》")
                                        }
                                    }
                                }
                                "delta" -> {
                                    answerBuilder.append(json.optString("content"))
                                    _uiState.update {
                                        it.copy(
                                            aiSession = it.aiSession.copy(
                                                loading = true,
                                                answer = answerBuilder.toString(),
                                                citations = citations.toList()
                                            )
                                        )
                                    }
                                    delay(35L)
                                }
                                "error" -> return false
                            }
                        }
                    }
                }
                _uiState.update {
                    it.copy(
                        aiSession = it.aiSession.copy(
                            loading = false,
                            answer = answerBuilder.toString(),
                            citations = citations.toList()
                        )
                    )
                }
                answerBuilder.isNotEmpty()
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun retrieveLocalTop3Chapters(
        chapters: List<LocalBookChapterEntity>,
        currentChapterIdx: Int,
        query: String
    ): List<LocalBookChapterEntity> {
        if (chapters.isEmpty()) return emptyList()
        val tokens = Regex("[\\p{IsHan}]{2,}|[A-Za-z0-9]{2,}")
            .findAll(query.lowercase(Locale.ROOT))
            .map { it.value }
            .distinct()
            .toList()

        return chapters.sortedByDescending { ch ->
            var score = if (ch.chapterIndex == currentChapterIdx) 6 else 0
            val lower = (ch.title + " " + ch.plainText).lowercase(Locale.ROOT)
            for (t in tokens) {
                if (lower.contains(t)) score += 3
            }
            score
        }.take(3)
    }

    private fun buildLocalGroundedAnswer(
        book: LocalBookEntity,
        chapterIndex: Int,
        sceneType: String,
        quoteText: String,
        question: String,
        primary: LocalBookChapterEntity?,
        topChunks: List<LocalBookChapterEntity>
    ): String {
        if (primary == null) {
            return "当前书籍《${book.title}》暂无可检索的正文切片。"
        }
        val summary = primary.summaryText.ifBlank { primary.plainText.take(120) }
        val excerpt = primary.plainText.take(140)
        return when (sceneType) {
            "SUMMARY" -> buildString {
                append("【本章核心脉络】\n")
                append("• 主题导览：$summary [出处: 第${primary.chapterIndex}章]\n")
                append("• 原文关键论据：“$excerpt…”\n")
                if (topChunks.size > 1) {
                    val rel = topChunks[1]
                    append("• 跨章呼应：可与${rel.title}（${rel.summaryText.take(48)}）对照研读 [出处: 第${rel.chapterIndex}章]。")
                }
            }
            "MINDMAP" -> buildString {
                append("《${book.title}》${primary.title} · 结构化提纲\n")
                append("├─ 1. 核心命题：$summary\n")
                if (quoteText.isNotBlank()) {
                    append("├─ 2. 重点摘录：“${quoteText.take(56)}”\n")
                } else {
                    append("├─ 2. 原文展开：${excerpt.take(64)}…\n")
                }
                append("└─ 3. 延伸思考：建议提取核心概念制作 SM-2 问答/挖空闪卡巩固 [出处: 第${primary.chapterIndex}章]。")
            }
            "EXPLAIN" -> buildString {
                if (quoteText.isNotBlank()) {
                    append("针对您划选的片段：“${quoteText.take(72)}”\n\n")
                }
                append("结合《${book.title}》${primary.title}上下文语境，该论述旨在阐明：$summary ")
                append("原文前后脉络指出：“${excerpt.take(88)}…” [出处: 第${primary.chapterIndex}章]。")
            }
            else -> buildString {
                append("针对提问「${question.take(40)}」，检索本书 Top-${topChunks.size} 相关章节后归纳如下：\n\n")
                append("1. 核心依据：$summary [出处: 第${primary.chapterIndex}章]\n")
                append("2. 原文佐证：“${excerpt.take(100)}…”\n")
                if (quoteText.isNotBlank()) {
                    append("3. 结合划选原文：“${quoteText.take(60)}”，可一键点击下方「转存 SM-2 闪卡」纳入间隔复习。")
                }
            }
        }
    }

    // ==================== 5. SM-2 闪卡创建（问答/挖空）、复习评分与知识星图 ====================

    fun createFlashcard(
        bookId: Long,
        bookTitle: String,
        cardType: String, // QA / CLOZE
        frontPrompt: String,
        backAnswer: String,
        annotationUuid: String = "manual-${System.currentTimeMillis()}"
    ) {
        val cleanFront = frontPrompt.trim()
        val cleanBack = backAnswer.trim()
        if (cleanFront.isBlank() || cleanBack.isBlank()) {
            showToast("闪卡正面与背面内容均不能为空")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val card = LocalReviewCardEntity(
                cardId = System.currentTimeMillis(),
                annotationUuid = annotationUuid,
                bookTitle = bookTitle.ifBlank { "随身笔记" },
                frontPrompt = cleanFront,
                backAnswer = cleanBack,
                easinessFactor = 2.5,
                intervalDays = 0,
                repetitions = 0,
                nextReviewAt = 0L,
                bookId = bookId,
                cardType = if (cardType.equals("CLOZE", true)) "CLOZE" else "QA",
                status = "NEW"
            )
            reviewCardDao.upsert(card)
            showToast("已加入 SM-2 每日记忆闪卡队列")

            bearerHeaderOrNull()?.let { token ->
                try {
                    cloudApi.createReviewCard(
                        token,
                        CreateCardRequest(bookId, annotationUuid, card.cardType, cleanFront, cleanBack)
                    )
                } catch (_: Exception) {
                }
            }
        }
    }

    fun submitFlashcardRating(
        card: LocalReviewCardEntity,
        quality: Int,
        result: Sm2Scheduler.ScheduleResult
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val todayStr = LocalDate.now().toString()
            val nextReviewMillis = now + result.intervalDays.coerceAtLeast(1) * 86_400_000L
            val nextStatus = if (quality == 1) "LEARNING" else "REVIEW"

            reviewCardDao.upsert(
                card.copy(
                    easinessFactor = result.easinessFactor,
                    intervalDays = result.intervalDays,
                    repetitions = result.repetitions,
                    nextReviewAt = nextReviewMillis,
                    status = nextStatus,
                    lastReviewedDate = todayStr
                )
            )

            statsAndClubDao.insertReviewLog(
                LocalReviewLogEntity(
                    cardId = card.cardId,
                    rating = quality,
                    wasNewCard = card.status == "NEW",
                    prevIntervalDays = card.intervalDays,
                    newIntervalDays = result.intervalDays,
                    reviewDate = todayStr,
                    reviewedAt = now
                )
            )

            val stat = statsAndClubDao.getDailyStat(todayStr) ?: LocalDailyStatEntity(date = todayStr)
            statsAndClubDao.upsertDailyStat(stat.copy(cardsReviewed = stat.cardsReviewed + 1))

            unlockBadgeIfNeeded("FIRST_REVIEW")
        }
    }

    fun deleteFlashcard(cardId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            reviewCardDao.deleteById(cardId)
            showToast("已删除该闪卡")
        }
    }

    /**
     * 与后端 KnowledgeGraphService 同构：提取所有划线批注的书目、#标签 与 [[双链概念]] 构建跨书知识星图
     */
    fun buildKnowledgeGraph(): Pair<List<GraphNodeUi>, List<GraphEdgeUi>> {
        val state = _uiState.value
        val booksMap = state.books.associateBy { it.bookId }
        val nodes = LinkedHashMap<String, GraphNodeUi>()
        val edges = mutableListOf<GraphEdgeUi>()

        for (anno in state.allAnnotations) {
            val bookNodeId = "book-${anno.bookId}"
            if (!nodes.containsKey(bookNodeId)) {
                val title = booksMap[anno.bookId]?.title ?: "书籍 #${anno.bookId}"
                nodes[bookNodeId] = GraphNodeUi(bookNodeId, title.take(12), "BOOK")
            }
            val noteNodeId = "note-${anno.annotationUuid}"
            val labelSrc = anno.noteContent.ifBlank { anno.quoteText }
            nodes[noteNodeId] = GraphNodeUi(noteNodeId, labelSrc.take(12), "NOTE")
            edges.add(GraphEdgeUi(bookNodeId, noteNodeId, "CONTAINS"))

            for (tag in extractHashTags(anno.noteContent)) {
                val tagId = "tag-$tag"
                nodes.putIfAbsent(tagId, GraphNodeUi(tagId, "#$tag", "TAG"))
                edges.add(GraphEdgeUi(noteNodeId, tagId, "TAGGED"))
            }
            for (concept in extractWikiLinks(anno.noteContent)) {
                val conceptId = "concept-$concept"
                nodes.putIfAbsent(conceptId, GraphNodeUi(conceptId, "[[$concept]]", "CONCEPT"))
                edges.add(GraphEdgeUi(noteNodeId, conceptId, "LINKS_TO"))
            }
        }
        return nodes.values.toList() to edges
    }

    // ==================== 6. 防剧透共读圈创建、邀请码加入与章节绑定发帖 ====================

    fun createReadingClub(book: LocalBookEntity, name: String, description: String, spoilerGuard: Boolean) {
        val cleanName = name.trim()
        if (cleanName.isBlank()) {
            showToast("请输入共读小组名称")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val code = "JR" + UUID.randomUUID().toString().replace("-", "").take(6).uppercase(Locale.ROOT)
            val club = LocalClubEntity(
                clubId = System.currentTimeMillis(),
                bookId = book.bookId,
                bookTitle = book.title,
                name = cleanName,
                description = description.trim().ifBlank { "围绕《${book.title}》按章节进度防剧透共读交流。" },
                inviteCode = code,
                spoilerGuardEnabled = spoilerGuard,
                memberCount = 1,
                joined = true
            )
            statsAndClubDao.upsertClub(club)
            unlockBadgeIfNeeded("CLUB_HOST")
            showToast("已创建共读小组「$cleanName」，邀请码：$code")

            bearerHeaderOrNull()?.let { token ->
                try {
                    cloudApi.createClub(token, CreateClubRequest(book.bookId, cleanName, club.description, spoilerGuard))
                } catch (_: Exception) {
                }
            }
        }
    }

    fun joinClubByCode(inviteCode: String) {
        val code = inviteCode.trim().uppercase(Locale.ROOT)
        if (code.length < 4) {
            showToast("请输入有效的共读邀请码（如 JR2026XY）")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val local = statsAndClubDao.getClubByCode(code)
            if (local != null) {
                statsAndClubDao.upsertClub(local.copy(joined = true))
                showToast("已加入共读小组：${local.name}")
                return@launch
            }
            val token = bearerHeaderOrNull()
            if (token != null) {
                try {
                    val resp = cloudApi.joinClub(token, JoinClubRequest(code))
                    if (resp.code == 200 && resp.data != null) {
                        val dto = resp.data
                        val bookTitle = bookDao.getBookById(dto.bookId)?.title ?: "共读书籍 #${dto.bookId}"
                        statsAndClubDao.upsertClub(
                            LocalClubEntity(
                                clubId = dto.id,
                                bookId = dto.bookId,
                                bookTitle = bookTitle,
                                name = dto.name,
                                description = dto.description,
                                inviteCode = dto.inviteCode,
                                spoilerGuardEnabled = dto.spoilerGuardEnabled,
                                memberCount = dto.memberCount,
                                joined = true
                            )
                        )
                        showToast("已通过云端邀请码加入「${dto.name}」")
                        return@launch
                    }
                } catch (_: Exception) {
                }
            }
            showToast("未找到邀请码为 $code 的共读小组")
        }
    }

    fun publishClubPost(
        club: LocalClubEntity,
        chapterIndex: Int,
        quoteText: String,
        content: String
    ) {
        val cleanContent = content.trim()
        if (cleanContent.isBlank()) {
            showToast("请输入您的共读想法内容")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val book = bookDao.getBookById(club.bookId)
            val totalCh = (book?.totalChapters ?: 4).coerceAtLeast(1)
            val safeCh = chapterIndex.coerceIn(1, totalCh)
            val unlockPct = ((safeCh.toDouble() / totalCh.toDouble()) * 100.0).coerceIn(1.0, 100.0)

            statsAndClubDao.insertClubPost(
                LocalClubPostEntity(
                    clubId = club.clubId,
                    bookId = club.bookId,
                    bookTitle = club.bookTitle,
                    authorName = prefs.userNickname,
                    unlockChapterIndex = safeCh,
                    unlockProgressPct = unlockPct,
                    quoteText = quoteText.trim(),
                    content = cleanContent,
                    isSelfPost = true
                )
            )
            unlockBadgeIfNeeded("CLUB_HOST")
            showToast("已发布第 $safeCh 章想法（未读至该章的书友将自动受防剧透保护）")

            bearerHeaderOrNull()?.let { token ->
                try {
                    cloudApi.publishClubPost(
                        token,
                        club.clubId,
                        PublishClubPostRequest(quoteText.trim(), cleanContent, safeCh)
                    )
                } catch (_: Exception) {
                }
            }
        }
    }

    // ==================== 7. 统计设置、冰冻卡、云同步、书摘图工坊与真实 ZIP 归档导出 ====================

    fun updateDailyGoalMinutes(minutes: Int) {
        val clamped = minutes.coerceIn(10, 120)
        prefs.dailyGoalMin = clamped
        _uiState.update { it.copy(dailyGoalMin = clamped) }
    }

    fun useStreakFreezeForYesterday() {
        if (prefs.streakFreezeCards <= 0) {
            showToast("本月连胜保护卡已用完，下月初将自动获赠 1 张")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val yesterday = LocalDate.now().minusDays(1).toString()
            val stat = statsAndClubDao.getDailyStat(yesterday) ?: LocalDailyStatEntity(date = yesterday)
            if (stat.goalAchieved || stat.usedStreakFreeze) {
                showToast("昨日已达标或已受保护，无需消耗连胜保护卡")
                return@launch
            }
            prefs.streakFreezeCards = (prefs.streakFreezeCards - 1).coerceAtLeast(0)
            statsAndClubDao.upsertDailyStat(stat.copy(usedStreakFreeze = true))
            _uiState.update { it.copy(streakFreezeCards = prefs.streakFreezeCards) }
            showToast("已使用 1 张连胜保护卡守护昨日阅读连胜记录")

            bearerHeaderOrNull()?.let { token ->
                try {
                    cloudApi.useStreakFreeze(token, mapOf("date" to yesterday))
                } catch (_: Exception) {
                }
            }
        }
    }

    fun syncWithCloudNow() {
        viewModelScope.launch(Dispatchers.IO) {
            if (bearerHeaderOrNull() == null) {
                showToast("当前为离线本地模式，登录云端账号后即可跨端同步")
                return@launch
            }
            val ok = syncWithCloudNowInternal()
            if (ok) {
                showToast("已完成云端增量同步与离线队列冲刷")
            } else {
                showToast("云端暂不可达，变更已安全保存在本地待网络恢复自动补传")
            }
        }
    }

    private suspend fun syncWithCloudNowInternal(): Boolean {
        val token = bearerHeaderOrNull() ?: return false
        val uid = prefs.userId
        if (uid <= 0L) return false
        return try {
            offlineRepo.flushPendingQueue(token)
            offlineRepo.pullRemoteDelta(token, uid)
            val shelfResp = cloudApi.listBookshelf(token, deleted = false)
            if (shelfResp.code == 200 && shelfResp.data != null) {
                for (rb in shelfResp.data) {
                    val local = bookDao.getBookById(rb.bookId)
                    if (local == null) {
                        bookDao.upsertBook(
                            LocalBookEntity(
                                bookId = rb.bookId,
                                title = rb.title,
                                author = rb.author,
                                format = rb.format,
                                fileSha256 = rb.fileHash,
                                totalWords = rb.totalWords,
                                localFilePath = null,
                                shelfGroup = rb.categoryName,
                                cachedOffline = false,
                                totalChapters = rb.totalChapters.coerceAtLeast(1),
                                readStatus = rb.readStatus,
                                pinned = rb.pinned,
                                rating = rb.rating ?: 0,
                                shortReview = rb.shortReview.orEmpty()
                            )
                        )
                    }
                }
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun openQuoteCardWorkshop(payload: QuoteSharePayload) {
        _uiState.update { it.copy(activeQuoteShare = payload) }
    }

    fun closeQuoteCardWorkshop() {
        _uiState.update { it.copy(activeQuoteShare = null) }
    }

    fun buildMarkdownExportText(filterBookId: Long? = null): String {
        val state = _uiState.value
        val booksMap = state.books.associateBy { it.bookId }
        val targetNotes = state.allAnnotations
            .filter { filterBookId == null || it.bookId == filterBookId }
            .sortedWith(compareBy({ it.bookId }, { it.chapterIndex }, { it.updatedAt }))

        val sb = StringBuilder("# 悦读云（JoyRead Cloud）个人读书笔记归档\n\n")
        if (targetNotes.isEmpty()) {
            sb.append("> 暂无划线与批注记录。在阅读器中长按划选正文即可添加书摘、#标签 与 [[双链]] 笔记。\n")
            return sb.toString()
        }
        val grouped = targetNotes.groupBy { it.bookId }
        for ((bId, notes) in grouped) {
            val book = booksMap[bId]
            sb.append("## 《${book?.title ?: "书籍 #$bId"}》")
            if (!book?.author.isNullOrBlank()) sb.append(" — ${book?.author}")
            sb.append("\n\n")
            for (n in notes) {
                sb.append("### 第 ${n.chapterIndex} 章\n\n")
                if (n.quoteText.isNotBlank()) {
                    sb.append("> ${n.quoteText.replace("\n", "\n> ")}\n\n")
                }
                if (n.noteContent.isNotBlank()) {
                    sb.append("- **思考批注**：${n.noteContent}\n\n")
                }
            }
        }
        return sb.toString()
    }

    /**
     * 导出真实全量个人数据主权归档包（.zip，内含 notes.md、bookshelf.json、flashcards.csv、reading_stats.json）
     */
    fun exportFullZipArchiveToUri(targetUri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val gson = GsonBuilder().setPrettyPrinting().create()
                val books = _uiState.value.books
                val cards = reviewCardDao.getAllCards()
                val stats = statsAndClubDao.getAllDailyStats()
                val md = buildMarkdownExportText(null)

                val csv = buildString {
                    append("cardId,bookTitle,cardType,frontPrompt,backAnswer,easinessFactor,intervalDays,repetitions\n")
                    for (c in cards) {
                        append("${c.cardId},\"${c.bookTitle.replace("\"", "\"\"")}\",${c.cardType},")
                        append("\"${c.frontPrompt.replace("\"", "\"\"")}\",\"${c.backAnswer.replace("\"", "\"\"")}\",")
                        append("${c.easinessFactor},${c.intervalDays},${c.repetitions}\n")
                    }
                }

                withContext(Dispatchers.IO) {
                    appContext.contentResolver.openOutputStream(targetUri)?.use { rawOut ->
                        ZipOutputStream(rawOut).use { zos ->
                            writeZipTextEntry(zos, "notes.md", md)
                            writeZipTextEntry(zos, "bookshelf.json", gson.toJson(books))
                            writeZipTextEntry(zos, "flashcards.csv", csv)
                            writeZipTextEntry(zos, "reading_stats.json", gson.toJson(stats))
                        }
                    }
                }
                showToast("已成功导出个人全量数据主权 ZIP 归档包（含 Markdown 笔记与闪卡 CSV）")
            } catch (e: Exception) {
                showToast("导出归档失败：${e.message ?: "存储写入异常"}")
            }
        }
    }

    private fun writeZipTextEntry(zos: ZipOutputStream, name: String, content: String) {
        zos.putNextEntry(ZipEntry(name))
        zos.write(content.toByteArray(StandardCharsets.UTF_8))
        zos.closeEntry()
    }

    private suspend fun unlockBadgeIfNeeded(code: String) {
        val badge = statsAndClubDao.getBadge(code) ?: return
        if (!badge.unlocked) {
            statsAndClubDao.upsertBadge(
                badge.copy(unlocked = true, unlockedAt = System.currentTimeMillis())
            )
            showToast("✦ 解锁新阅读勋章：【${badge.badgeName}】")
        }
    }

    private fun enqueueBackgroundSyncIfLoggedIn() {
        val token = bearerHeaderOrNull() ?: return
        if (prefs.userId > 0L) {
            SyncWorker.enqueueConnectedSync(appContext, token, prefs.userId)
        }
    }

    private fun bearerHeaderOrNull(): String? =
        prefs.accessToken.takeIf { it.isNotBlank() }?.let { "Bearer $it" }

    companion object {
        private val TAG_REGEX = Regex("#([\\p{IsHan}A-Za-z0-9_\\-]{1,24})")
        private val WIKI_LINK_REGEX = Regex("\\[\\[([^\\]]{1,40})]]")

        fun extractHashTags(text: String): List<String> =
            TAG_REGEX.findAll(text).map { it.groupValues[1] }.distinct().toList()

        fun extractWikiLinks(text: String): List<String> =
            WIKI_LINK_REGEX.findAll(text).map { it.groupValues[1].trim() }
                .filter { it.isNotEmpty() }.distinct().toList()

        /**
         * 与后端 ClubAndStatsService.calculateCurrentStreak 100% 同构的真实连续打卡计算逻辑：
         * 新下载无记录时返回 0。
         */
        fun calculateStreakDays(stats: List<LocalDailyStatEntity>, today: LocalDate): Int {
            if (stats.isEmpty()) return 0
            val byDate = stats.associateBy { it.date }
            var streak = 0
            var cursor = today
            val todayStat = byDate[cursor.toString()]
            if (todayStat == null || (!todayStat.goalAchieved && !todayStat.usedStreakFreeze)) {
                cursor = cursor.minusDays(1)
            }
            while (true) {
                val st = byDate[cursor.toString()]
                if (st != null && (st.goalAchieved || st.usedStreakFreeze)) {
                    streak++
                    cursor = cursor.minusDays(1)
                } else {
                    break
                }
            }
            return streak
        }
    }
}
