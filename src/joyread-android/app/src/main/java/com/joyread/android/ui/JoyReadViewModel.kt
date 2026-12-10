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
import com.joyread.android.data.auth.TokenStore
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
import com.joyread.android.data.remote.ApiErrorMessages
import com.joyread.android.data.remote.ApiResult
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
import com.joyread.android.data.remote.safeApiCall
import com.joyread.android.data.repository.OfflineFirstRepository
import com.joyread.android.data.sync.SyncWorker
import com.joyread.android.domain.clip.ClipResult
import com.joyread.android.domain.clip.WebClipper
import com.joyread.android.domain.parser.LocalBookImportParser
import com.joyread.android.domain.search.InBookSearcher
import com.joyread.android.domain.sm2.Sm2Scheduler
import com.joyread.android.ui.widget.JoyReadWidgetProvider
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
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
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.time.LocalDate
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import javax.inject.Inject

data class UndoBannerState(
    val id: String,
    val message: String,
    val secondsLeft: Int
)

/** D3：轻提示级别。错误用红色、警告用琥珀、成功用绿色，避免「什么都一样」看不出严重程度。 */
enum class ToastLevel { INFO, SUCCESS, WARNING, ERROR }

data class AiCompanionSessionUi(
    val loading: Boolean = false,
    val sceneType: String = "SUMMARY",
    val question: String = "",
    val answer: String = "",
    val citations: List<String> = emptyList(),
    val errorMessage: String? = null,
    /** BUG-31：降级提示，例如「当前离线，以下为本地摘要（非 AI 生成）」 */
    val notice: String? = null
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
    /** D3：提示级别，用于区分成功/警告/错误（颜色与图标不同）。 */
    val toastLevel: ToastLevel = ToastLevel.INFO,
    /** BUG-20：提示的序号，用来避免「同一句提示出现两次，第一个计时器把第二次提前清掉」 */
    val toastSeq: Long = 0L,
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
    /** BUG-12：音量键翻页开关，可在阅读器「排版护眼」里关闭 */
    val readerVolumeKeyTurn: Boolean = true,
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
    /** 已采集的真实读速样本数；不足时「我的」页读速显示「测算中」。 */
    val readingSpeedSamples: Int = 0,
    val dailyGoalMin: Int = ColdStartSeedData.INITIAL_DAILY_GOAL_MIN,
    val totalPomodoros: Int = 0,
    val badges: List<LocalBadgeEntity> = emptyList(),
    val pendingSyncCount: Int = 0,
    /** BUG-01：被服务端拒绝、重试超限的改动数，需要在界面上单独提示而不是静默丢弃 */
    val deadSyncCount: Int = 0,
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
    private val okHttpClient: OkHttpClient,
    private val tokenStore: TokenStore,
    private val webClipper: WebClipper,
    private val bookImporter: com.joyread.android.domain.imports.BookImporter
) : ViewModel() {

    /**
     * 协程未捕获异常的兜底。
     *
     * 此前全量 viewModelScope.launch 均未做异常处理，协程内任何异常
     * （数据库 SQLiteException、解析 NumberFormatException、IO 失败等）
     * 都会直接传播到线程未捕获处理器，表现为随机闪退。
     * 这里统一接管：记录日志 + 落盘诊断 + 提示用户，而不是让进程退出。
     */
    private val crashGuard: CoroutineExceptionHandler by lazy {
        CoroutineExceptionHandler { _, e ->
            android.util.Log.e("JoyReadVM", "协程未捕获异常: ${e.message}", e)
            runCatching {
                com.joyread.android.ui.reader.ReaderDiagnostics.record(
                    "VM_CRASH",
                    mapOf("type" to e.javaClass.simpleName, "msg" to (e.message ?: "-"))
                )
            }
            _uiState.update { state ->
                state.copy(toastMessage = "操作未能完成，请重试")
            }
        }
    }

    /** 带异常兜底的 launch，替代裸 viewModelScope.launch。 */
    private fun launchSafe(
        context: CoroutineContext = EmptyCoroutineContext,
        block: suspend CoroutineScope.() -> Unit
    ): Job = viewModelScope.launch(context + crashGuard, block = block)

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
            readerVolumeKeyTurn = prefs.readerVolumeKeyTurn,
            streakFreezeCards = prefs.streakFreezeCards,
            avgReadingCpm = prefs.avgReadingCpm,
            readingSpeedSamples = prefs.readingSpeedSamples,
            dailyGoalMin = prefs.dailyGoalMin,
            totalPomodoros = prefs.totalPomodoros
        )
    )
    val uiState: StateFlow<JoyReadUiState> = _uiState.asStateFlow()

    private var activeReaderJob: Job? = null
    private var undoCountdownJob: Job? = null
    private var pendingUndoRestore: (suspend () -> Unit)? = null
    private var pendingUndoCommit: (suspend () -> Unit)? = null

    /** 闪卡主键种子（毫秒 × 1000），自增后保证同一毫秒内创建的卡片也不会撞主键。 */
    private val cardIdSeed = java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis() * 1000L)

    /** 提示序号（BUG-20），showToast 可能从任意线程调用。 */
    private val toastSeq = java.util.concurrent.atomic.AtomicLong(0L)

    /** BUG-22：进度落盘节流（按书记录上次写入时间与章节）。 */
    private val lastProgressWriteAt = java.util.concurrent.ConcurrentHashMap<Long, Long>()
    private val lastProgressChapter = java.util.concurrent.ConcurrentHashMap<Long, Int>()

    /** BUG-35：同一张卡的评分去重时间戳。 */
    private val ratingGuard = java.util.concurrent.ConcurrentHashMap<Long, Long>()

    /** BUG-33：导入互斥标志，防止连点两次导入两本。 */
    private val importInFlight = java.util.concurrent.atomic.AtomicBoolean(false)

    private fun nextCardId(): Long = cardIdSeed.incrementAndGet()

    init {
        prefs.ensureMonthlyFreezeCardGrant()
        bootstrapDatabaseAndFlows()
    }

    private fun bootstrapDatabaseAndFlows() {
        launchSafe(Dispatchers.IO) {
            ensureColdStartSeeded()
            if (prefs.privacyAccepted) {
                consumePendingExternalSharedUrls()
            }
            _uiState.update {
                it.copy(
                    initialized = true,
                    streakFreezeCards = prefs.streakFreezeCards,
                    avgReadingCpm = prefs.avgReadingCpm,
                    readingSpeedSamples = prefs.readingSpeedSamples,
                    dailyGoalMin = prefs.dailyGoalMin
                )
            }
        }

        // 1. 监听书架与回收站
        launchSafe {
            bookDao.observeAllBooks().collect { books ->
                _uiState.update { state ->
                    val refreshedActive = state.activeBook?.let { ab -> books.find { it.bookId == ab.bookId } ?: ab }
                    state.copy(books = books, activeBook = refreshedActive)
                }
            }
        }
        launchSafe {
            bookDao.observeDeletedBooks().collect { bin ->
                _uiState.update { it.copy(deletedBooks = bin) }
            }
        }

        // 2. 监听全量阅读进度
        launchSafe {
            progressQueryDao.observeAllProgress().collect { list ->
                val map = list.associateBy { it.bookId }
                _uiState.update { it.copy(progressByBookId = map) }
            }
        }

        // 3. 监听全量笔记、闪卡与复习日志
        launchSafe {
            annotationQueryDao.observeAllActiveAnnotations().collect { notes ->
                _uiState.update { it.copy(allAnnotations = notes) }
            }
        }
        launchSafe {
            reviewCardDao.observeAllCards().collect { cards ->
                _uiState.update { it.copy(allCards = cards) }
                refreshDueCards()
            }
        }
        // BUG-16：到期判定依赖「当前时间」，而卡片表的 Flow 只在数据变化时才发射。
        // 卡片躺在那里不动、时间走过到期点，待复习队列不会自己更新（第二天打开还是空的）。
        // 这里每分钟重算一次，界面回到前台时也会再算一次。
        launchSafe {
            while (true) {
                delay(60_000L)
                refreshDueCards()
            }
        }
        launchSafe {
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
        launchSafe {
            statsAndClubDao.observeDailyStats().collect { stats ->
                val todayStr = LocalDate.now().toString()
                val todaySec = stats.find { it.date == todayStr }?.durationSeconds ?: 0
                val totalSec = stats.sumOf { it.durationSeconds }
                val totalWords = stats.sumOf { it.wordsRead }
                val streak = Companion.calculateStreakDays(stats, LocalDate.now())
                _uiState.update { cur ->
                    // B1：阅读心跳每 15 秒落一次库，这里如果每次都全量刷新状态，
                    // 根布局（书架 / 共读 / 我的）会跟着一起重组，阅读时明显掉帧。
                    // 阅读器打开期间只在「时长跨过 60 秒」或出现结构性变化时才发布，
                    // 关闭阅读器后立即发布一次，保证「我的」页数字是准的。
                    val deltaSec = todaySec - cur.todayDurationSeconds
                    val structuralChange = cur.dailyStats.size != stats.size ||
                        cur.streakDays != streak ||
                        cur.totalWordsRead != totalWords
                    val readingOpen = cur.activeBook != null
                    val shouldPublish = !readingOpen || deltaSec >= 60 || deltaSec < 0 || structuralChange
                    if (!shouldPublish) {
                        cur
                    } else {
                        cur.copy(
                            dailyStats = stats,
                            todayDurationSeconds = todaySec,
                            totalDurationSeconds = totalSec,
                            totalWordsRead = totalWords,
                            streakDays = streak
                        )
                    }
                }
            }
        }
        launchSafe {
            statsAndClubDao.observeBadges().collect { badges ->
                _uiState.update { it.copy(badges = badges) }
            }
        }
        launchSafe {
            statsAndClubDao.observeClubs().collect { clubs ->
                _uiState.update { it.copy(clubs = clubs) }
            }
        }
        launchSafe {
            statsAndClubDao.observeAllClubPosts().collect { posts ->
                _uiState.update { it.copy(clubPosts = posts) }
            }
        }
        launchSafe {
            statsAndClubDao.observePendingSyncCount().collect { cnt ->
                _uiState.update { it.copy(pendingSyncCount = cnt) }
            }
        }
        launchSafe {
            statsAndClubDao.observeDeadSyncCount().collect { cnt ->
                _uiState.update { it.copy(deadSyncCount = cnt) }
            }
        }
        // BUG-25：refresh token 也失效时，Authenticator 会标记会话过期，这里统一提示并退出登录态
        launchSafe {
            tokenStore.sessionExpired.collect { expired ->
                if (expired) {
                    _uiState.update {
                        it.copy(
                            isLoggedIn = false,
                            userNickname = "本地书友",
                            userEmail = "",
                            onlineDevices = emptyList(),
                            showAuthScreen = true
                        )
                    }
                    showToast("登录已过期，请重新登录；本机藏书与笔记不受影响", ToastLevel.WARNING)
                    tokenStore.acknowledgeExpired()
                }
            }
        }
    }

    /**
     * BUG-16：按当前时间重算待复习队列。
     * 由三处触发：卡片表变化、每分钟计时器、界面回到前台。
     */
    fun refreshDueCards() {
        val now = System.currentTimeMillis()
        val due = _uiState.value.allCards.filter { it.nextReviewAt <= now }
        if (due != _uiState.value.dueCards) {
            _uiState.update { it.copy(dueCards = due) }
        }
    }

    private suspend fun ensureColdStartSeeded() {        // 成就徽章元数据始终保证存在，供阅读行为触发解锁
        if (statsAndClubDao.getBadge("FIRST_READ") == null) {
            statsAndClubDao.upsertBadges(ColdStartSeedData.buildInitialBadges())
        }
        // 全新安装保持空书架，藏书由用户自行导入
        purgeUnreadSampleBooks()
        // 共读圈同样保持为空，清掉旧版本写入的示例小组与虚构帖子
        purgeSeedClubs()
        if (!prefs.initialSeedDone) {
            prefs.initialSeedDone = true
        }
    }

    /**
     * 清理历史版本预置的示例书。
     * 仅删除「从未打开过」（lastReadAt == 0）的示例书，
     * 避免误删用户已在示例书上产生的阅读进度、批注与书签。
     */
    /**
     * 清理旧版本预置的示例共读小组（软件工程深度共读营 / B612 星球夜读会）及其虚构书友帖子。
     * 用户在这两个小组里自己发过想法的，保留小组和自己的帖子，只删虚构帖子。
     */
    private suspend fun purgeSeedClubs() {
        val seedClubIds = ColdStartSeedData.buildInitialClubs().map { it.clubId }
        statsAndClubDao.deleteSeedClubPosts(seedClubIds)
        for (clubId in seedClubIds) {
            if (statsAndClubDao.countSelfPosts(clubId) == 0) {
                statsAndClubDao.deleteClubById(clubId)
            }
        }
    }

    private suspend fun purgeUnreadSampleBooks() {
        val seedShaList = listOf("a".repeat(64), "b".repeat(64))
        for (sha in seedShaList) {
            val sample = bookDao.getBookBySha256(sha) ?: continue
            if (!sample.isPublicSample || sample.lastReadAt > 0L) continue
            chapterDao.deleteChaptersForBook(sample.bookId)
            bookDao.deletePermanently(sample.bookId)
        }
    }

    fun showToast(msg: String, level: ToastLevel = ToastLevel.INFO) {
        val seq = toastSeq.incrementAndGet()
        _uiState.update { it.copy(toastMessage = msg, toastSeq = seq, toastLevel = level) }
        launchSafe {
            delay(3200L)
            // 只清掉「自己这一条」：期间又弹了同样的提示，序号已经变了，不能把它清掉
            _uiState.update { state ->
                if (state.toastSeq == seq) state.copy(toastMessage = null) else state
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
        launchSafe(Dispatchers.IO) {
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
        if (!cleanEmail.contains("@") || password.isBlank()) {
            showToast("请输入有效的邮箱地址与密码")
            return
        }
        _uiState.update { it.copy(authBusy = true) }
        launchSafe(Dispatchers.IO) {
            // BUG-27：把业务错误和网络错误分开，密码错误/账号锁定/邮箱已注册都要给出准确提示
            val result = safeApiCall {
                cloudApi.login(
                    AuthLoginRequest(
                        email = cleanEmail,
                        password = password,
                        deviceId = prefs.getOrCreatePrivacySafeDeviceId(),
                        platform = "ANDROID",
                        deviceName = android.os.Build.MODEL ?: "Android-Device"
                    )
                )
            }
            when (result) {
                is ApiResult.Success -> {
                    applyAuthSession(result.data.accessToken, result.data.refreshToken, result.data.user)
                    syncWithCloudNowInternal()
                    showToast("欢迎回来，${prefs.userNickname}！已开启跨端云同步")
                }
                is ApiResult.BizError -> {
                    _uiState.update { it.copy(authBusy = false) }
                    showToast(ApiErrorMessages.forAuth(result.code, result.message))
                }
                is ApiResult.AuthExpired -> {
                    _uiState.update { it.copy(authBusy = false) }
                    showToast("登录未成功，请检查邮箱与密码")
                }
                is ApiResult.NetworkError -> {
                    _uiState.update { it.copy(authBusy = false) }
                    showToast("现在连不上云端服务器（可先免登录离线阅读，或在设置中检查服务器地址）")
                }
            }
        }
    }

    fun register(email: String, nickname: String, password: String) {
        val cleanEmail = email.trim()
        val cleanNick = nickname.trim().ifBlank { cleanEmail.substringBefore('@') }
        if (!cleanEmail.contains("@")) {
            showToast("请输入有效的邮箱地址")
            return
        }
        // BUG-40：前端规则必须和服务端一致（8–32 位且同时包含字母和数字），避免提交后才被拒
        if (!PASSWORD_RULE.matches(password)) {
            showToast("密码需为 8–32 位，且同时包含字母和数字")
            return
        }
        _uiState.update { it.copy(authBusy = true) }
        launchSafe(Dispatchers.IO) {
            val result = safeApiCall {
                cloudApi.register(
                    AuthRegisterRequest(
                        email = cleanEmail,
                        password = password,
                        nickname = cleanNick,
                        deviceId = prefs.getOrCreatePrivacySafeDeviceId(),
                        platform = "ANDROID",
                        deviceName = android.os.Build.MODEL ?: "Android-Device"
                    )
                )
            }
            when (result) {
                is ApiResult.Success -> {
                    applyAuthSession(result.data.accessToken, result.data.refreshToken, result.data.user)
                    syncWithCloudNowInternal()
                    showToast("注册成功！已为您开启跨端云书架同步")
                }
                is ApiResult.BizError -> {
                    _uiState.update { it.copy(authBusy = false) }
                    showToast(ApiErrorMessages.forAuth(result.code, result.message))
                }
                is ApiResult.AuthExpired -> {
                    _uiState.update { it.copy(authBusy = false) }
                    showToast("注册未成功，请稍后重试")
                }
                is ApiResult.NetworkError -> {
                    _uiState.update { it.copy(authBusy = false) }
                    showToast("现在连不上云端服务器，您可以先点击「免登录离线体验」使用全部本地功能")
                }
            }
        }
    }

    private suspend fun applyAuthSession(
        accessToken: String,
        refreshToken: String,
        user: com.joyread.android.data.remote.RemoteUserDto?
    ) {
        val previousOwner = prefs.lastOwnerUserId
        val newUserId = user?.id ?: 0L
        val switchedAccount = previousOwner > 0L && newUserId > 0L && previousOwner != newUserId

        tokenStore.save(accessToken, refreshToken)
        prefs.authOnboardingHandled = true
        if (user != null) {
            prefs.userId = user.id
            prefs.userEmail = user.email
            prefs.userNickname = user.nickname.ifBlank { "悦读书友" }
            prefs.dailyGoalMin = user.dailyGoalMin
            prefs.avgReadingCpm = user.avgReadingCpm
            prefs.streakFreezeCards = user.streakFreezeCount
            prefs.lastOwnerUserId = user.id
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
                readingSpeedSamples = prefs.readingSpeedSamples,
                streakFreezeCards = prefs.streakFreezeCards
            )
        }

        // BUG-28：换了账号还沿用上一个人的本地批注、进度和待同步队列，
        // 第一次同步就会把别人的笔记推到新账号下。这里在登录后立刻隔离。
        if (switchedAccount) {
            isolateLocalDataForNewAccount()
            showToast("检测到账号切换，已清理上一位账号在本机的笔记与阅读进度")
        }
    }

    /**
     * 换账号后的本地数据隔离：
     * - 清空待同步队列（绝不能把上一个账号的改动推到新账号）；
     * - 清空批注、书签、进度、闪卡与统计（这些表没有按用户区分，只能整体清理）；
     * - 清空同步水位线，让新账号从头拉取自己的云端数据。
     * 已导入的书本身保留，避免用户重复导入文件。
     */
    private suspend fun isolateLocalDataForNewAccount() {
        offlineRepo.clearPendingQueue()
        annotationQueryDao.clearAll()
        bookmarkDao.clearAll()
        progressQueryDao.clearAll()
        reviewCardDao.clearAll()
        statsAndClubDao.clearReviewLogs()
        statsAndClubDao.clearDailyStats()
        statsAndClubDao.clearSyncMeta()
        _uiState.update {
            it.copy(
                activeBook = null,
                activeBookChapters = emptyList(),
                activeBookAnnotations = emptyList(),
                activeBookBookmarks = emptyList(),
                allAnnotations = emptyList(),
                allCards = emptyList(),
                dueCards = emptyList(),
                progressByBookId = emptyMap(),
                dailyStats = emptyList(),
                todayDurationSeconds = 0,
                totalDurationSeconds = 0,
                totalWordsRead = 0,
                streakDays = 0
            )
        }
    }

    fun logout() {
        val bearer = tokenStore.bearerOrNull()
        // 立刻清掉本地会话，界面马上回到未登录态
        prefs.clearAuthSessionOnly()
        tokenStore.acknowledgeExpired()
        _uiState.update {
            it.copy(
                isLoggedIn = false,
                userNickname = "本地书友",
                userEmail = "",
                onlineDevices = emptyList()
            )
        }
        showToast("已退出云端账号，本地藏书与笔记已保留")

        launchSafe(Dispatchers.IO) {
            // 1. 取消已排队的后台同步，避免带着旧令牌继续执行
            SyncWorker.cancelConnectedSync(appContext)
            // 2. 通知服务端撤销当前设备授权（尽力而为，失败不影响本地退出）
            if (bearer != null) {
                try {
                    val devices = cloudApi.listDevices(bearer)
                    val myDeviceId = prefs.getOrCreatePrivacySafeDeviceId()
                    devices.data?.firstOrNull { it.deviceId == myDeviceId }?.let { mine ->
                        cloudApi.revokeDevice(bearer, mine.id)
                    }
                } catch (_: Exception) {
                }
            }
        }
    }

    fun refreshOnlineDevices() {
        val token = bearerHeaderOrNull() ?: return
        launchSafe(Dispatchers.IO) {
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
        launchSafe(Dispatchers.IO) {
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
        launchSafe(Dispatchers.IO) {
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
                    readingSpeedSamples = prefs.readingSpeedSamples,
                    dailyGoalMin = prefs.dailyGoalMin,
                    totalPomodoros = 0
                )
            }
            showToast("已清空全部历史数据并恢复至首次下载初始状态")
        }
    }

    // ==================== 2. 本地电子书导入 (EPUB/PDF/TXT)、SHA-256 秒传与网页剪藏 ====================

    /**
     * 本地电子书导入。
     *
     * 2026-12-10：从 WorkManager 前台任务改回 ViewModel 协程。
     *
     * 原实现把导入交给 WorkManager，但实际表现是「点了提示已开始导入，之后毫无动静」：
     * 任务入队成功、doWork 却从未进入，既没有进度通知也没有失败通知。
     * 由于通知通道本身受 Android 13+ 权限限制，用户拿不到任何线索，排查成本极高。
     *
     * 改回进程内导入后：BookImporter 内部已切到 Dispatchers.IO，导入前会先把 URI 流
     * 复制到 cacheDir，不依赖跨进程的 URI 持久授权；成功/失败都直接 toast 告知。
     * 代价是用户切到后台时可能被系统回收，但相比「静默无反应」，可观测性更重要。
     */
    fun importLocalBookFromUri(uri: Uri) {
        // BUG-33：连点两次会重复导入，用互斥标志挡住
        if (!importInFlight.compareAndSet(false, true)) {
            showToast("正在导入上一本书，请稍候")
            return
        }
        com.joyread.android.domain.analytics.LocalAnalytics.log(
            "import_start", "uri" to uri.lastPathSegment
        )
        showToast("正在导入，请稍候…")

        launchSafe {
            try {
                val outcome = bookImporter.import(uri)
                when (outcome) {
                    is com.joyread.android.domain.imports.ImportOutcome.Imported ->
                        showToast("《${outcome.title}》已导入，共 ${outcome.chapterCount} 章")
                    is com.joyread.android.domain.imports.ImportOutcome.Duplicate ->
                        showToast("《${outcome.title}》已在书架中，无需重复导入")
                    is com.joyread.android.domain.imports.ImportOutcome.Failed ->
                        showToast("导入失败：${outcome.reason}")
                }
            } catch (e: Exception) {
                android.util.Log.e("JoyReadImport", "导入异常", e)
                runCatching {
                    com.joyread.android.ui.reader.ReaderDiagnostics.record(
                        "IMPORT_CRASH",
                        mapOf(
                            "type" to e.javaClass.simpleName,
                            "msg" to (e.message ?: "-")
                        )
                    )
                }
                showToast("导入失败：${e.message ?: e.javaClass.simpleName}")
            } finally {
                importInFlight.set(false)
            }
        }
    }


    /**
     * 消费后台导入任务留下的失败原因。
     *
     * 导入跑在 WorkManager 里，结果通过通知告知。但 Android 13+ 用户若拒绝通知权限，
     * 通知栏什么都不会出现，用户只能感知到「点了导入没反应」。这里在回到前台时
     * 把最近一次失败原因用 toast 补上，保证任何情况下都有明确反馈。
     */
    fun consumeImportFailureNotice() {
        runCatching {
            val sp = appContext.getSharedPreferences(
                com.joyread.android.data.sync.ImportBookWorker.PREFS_IMPORT,
                Context.MODE_PRIVATE
            )
            val reason = sp.getString(
                com.joyread.android.data.sync.ImportBookWorker.KEY_LAST_ERROR, null
            )
            val at = sp.getLong(
                com.joyread.android.data.sync.ImportBookWorker.KEY_LAST_ERROR_AT, 0L
            )
            // 读完即清，避免每次切前台都重复提示
            sp.edit()
                .remove(com.joyread.android.data.sync.ImportBookWorker.KEY_LAST_ERROR)
                .apply()
            // 只提示 5 分钟内的失败，太久远的没有提示价值
            if (!reason.isNullOrBlank() && System.currentTimeMillis() - at <= 5 * 60_000L) {
                showToast("导入失败：$reason")
            }
        }
    }

    fun clipWebArticle(url: String, optionalContent: String = "") {
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("http://", true) && !cleanUrl.startsWith("https://", true)) {
            showToast("请输入以 http:// 或 https:// 开头的有效网页链接")
            return
        }
        launchSafe(Dispatchers.IO) {
            when (val result = webClipper.clip(cleanUrl, optionalContent)) {
                is ClipResult.Added -> showToast("《${result.title}》已去噪封装入库至「稍后阅读」")
                is ClipResult.Duplicate -> showToast("该网页长文已在「${result.shelfGroup}」书架中")
                is ClipResult.InvalidUrl -> showToast("请输入以 http:// 或 https:// 开头的有效网页链接")
                is ClipResult.Failed -> showToast("网页正文抽取失败，请检查链接或稍后重试")
            }
        }
    }

    /**
     * BUG-10：系统分享队列的兜底消费。
     * 分享时已经提交了 WorkManager 任务，这里处理的是极端情况下没跑成的残留 URL
     * （进程被杀、系统限制后台）。界面回到前台时调用一次即可。
     */
    fun consumePendingSharedClips() {
        launchSafe(Dispatchers.IO) {
            val urls = prefs.drainPendingSharedClipUrls()
            for (u in urls) {
                val result = webClipper.clip(u)
                if (result is ClipResult.Added) {
                    showToast("已从分享队列剪藏《${result.title}》")
                }
            }
        }
    }

    private suspend fun consumePendingExternalSharedUrls() {
        val urls = prefs.drainPendingSharedClipUrls()
        for (u in urls) {
            webClipper.clip(u)
        }
    }

    // ==================== 3. 书架管理、回收站与 5 秒乐观撤销安全网 ====================

    fun toggleBookPinned(book: LocalBookEntity) {
        launchSafe(Dispatchers.IO) {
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
        launchSafe(Dispatchers.IO) {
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
        launchSafe(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            bookDao.upsertBook(book.copy(deleted = true, deletedAt = now))
            // BUG-08：云端删除改成同步队列里的一条记录，立刻入队。
            // 这样即使 5 秒内又删了别的书（新横幅会取消上一个倒计时）、或者直接退出应用，
            // 这条删除也不会丢，联网后自动补上。
            offlineRepo.queueBookDelete(book.bookId, now)
            enqueueBackgroundSyncIfLoggedIn()
            JoyReadWidgetProvider.clearIfShowing(appContext, book.bookId)

            start5SecondUndoBanner(
                id = "del-book-${book.bookId}",
                message = "已将《${book.title}》移入回收站（30 天内可恢复）",
                onUndo = {
                    bookDao.upsertBook(book.copy(deleted = false, deletedAt = 0L))
                    offlineRepo.queueBookRestore(book.bookId, System.currentTimeMillis())
                    enqueueBackgroundSyncIfLoggedIn()
                    showToast("已撤销删除《${book.title}》")
                }
            )
        }
    }

    fun restoreBookFromRecycleBin(book: LocalBookEntity) {
        launchSafe(Dispatchers.IO) {
            bookDao.upsertBook(book.copy(deleted = false, deletedAt = 0L))
            // BUG-08：恢复同样入队，不再依赖一次性的网络调用
            offlineRepo.queueBookRestore(book.bookId, System.currentTimeMillis())
            enqueueBackgroundSyncIfLoggedIn()
            showToast("已从回收站恢复《${book.title}》")
        }
    }

    fun permanentlyDeleteBook(book: LocalBookEntity) {
        launchSafe(Dispatchers.IO) {
            // BUG-09：在一个事务里级联清理章节、进度、批注、书签、闪卡与同步队列。
            // 原来只删了书/章节/进度，其余数据留成孤儿，下次同步还会把它们推到服务端。
            bookDao.purgeBookCascade(book.bookId)
            book.localFilePath?.let { File(it).delete() }
            // BUG-38：删掉的书不能继续留在桌面小组件上
            JoyReadWidgetProvider.clearIfShowing(appContext, book.bookId)
            showToast("已彻底移除《${book.title}》及其笔记、闪卡与阅读记录")
        }
    }

    private fun start5SecondUndoBanner(
        id: String,
        message: String,
        onUndo: suspend () -> Unit,
        onCommitAfterTimeout: (suspend () -> Unit)? = null
    ) {
        // BUG-08：新横幅会取消上一个倒计时，上一项的「到期提交」就永远不会执行。
        // 先把上一项立即提交，再开始新的倒计时。
        commitPendingUndo()
        pendingUndoRestore = onUndo
        pendingUndoCommit = onCommitAfterTimeout
        undoCountdownJob = launchSafe(Dispatchers.IO) {
            for (sec in 5 downTo 1) {
                _uiState.update { it.copy(undoBanner = UndoBannerState(id, message, sec)) }
                delay(1000L)
            }
            pendingUndoRestore = null
            pendingUndoCommit = null
            _uiState.update { it.copy(undoBanner = null) }
            onCommitAfterTimeout?.invoke()
        }
    }

    /** 立即执行上一项尚未到期的「提交」动作（如果有）。 */
    private fun commitPendingUndo() {
        val commit = pendingUndoCommit
        pendingUndoRestore = null
        pendingUndoCommit = null
        undoCountdownJob?.cancel()
        undoCountdownJob = null
        if (commit != null) {
            launchSafe(Dispatchers.IO) { commit() }
        }
        _uiState.update { it.copy(undoBanner = null) }
    }

    fun triggerUndo() {
        val restoreBlock = pendingUndoRestore ?: return
        pendingUndoRestore = null
        pendingUndoCommit = null
        undoCountdownJob?.cancel()
        _uiState.update { it.copy(undoBanner = null) }
        launchSafe(Dispatchers.IO) {
            restoreBlock()
        }
    }

    // ==================== 4. 多格式沉浸阅读器、心跳统计、划线批注与 AI 伴读 ====================

    fun openBookById(bookId: Long) {
        val target = _uiState.value.books.find { it.bookId == bookId }
        if (target == null) {
            // BUG-38：书已被删除时，小组件还留着旧入口，点进来不能毫无反应
            showToast("这本书已不在书架上，可能已被删除")
            return
        }
        openBook(target)
    }

    fun openBook(book: LocalBookEntity) {
        // D10：本地埋点（不上报），用来判断功能使用情况
        com.joyread.android.domain.analytics.LocalAnalytics.log(
            "open_book", "bookId" to book.bookId, "format" to book.format
        )
        activeReaderJob?.cancel()
        val now = System.currentTimeMillis()
        val showRecap = book.lastReadAt > 0L && (now - book.lastReadAt) >= 72L * 3600_000L

        _uiState.update {
            it.copy(
                activeBook = book,
                show72hRecapBanner = showRecap,
                aiSession = AiCompanionSessionUi(),
                // 先清空上一本的章节/批注/书签，避免切换书籍时串书
                activeBookChapters = emptyList(),
                activeBookAnnotations = emptyList(),
                activeBookBookmarks = emptyList()
            )
        }

        activeReaderJob = launchSafe {
            launch(Dispatchers.IO) {
                val updatedStatus = if (book.readStatus == "WANT") "READING" else book.readStatus
                bookDao.upsertBook(book.copy(readStatus = updatedStatus, lastReadAt = now))
            }
            // 三个 Flow 都要确认「自己仍属于当前打开的书」。
            // 快速连点两本书时，cancel() 到 collect 真正停下之间有延迟，
            // 上一本书晚到的一次发射会把当前书的目录/批注/书签覆盖掉（串书）。
            launch {
                // 使用轻量级目录投影流，避免百万字长篇小说一次性拉取全部 HTML 触发 SQLite CursorWindow 2MB 溢出
                chapterDao.observeChapterOutlines(book.bookId).collect { chs ->
                    if (_uiState.value.activeBook?.bookId == book.bookId) {
                        _uiState.update { it.copy(activeBookChapters = chs) }
                    }
                }
            }
            launch {
                annotationDao.observeAnnotations(book.bookId).collect { annos ->
                    if (_uiState.value.activeBook?.bookId == book.bookId) {
                        _uiState.update { it.copy(activeBookAnnotations = annos) }
                    }
                }
            }
            launch {
                bookmarkDao.observeBookmarks(book.bookId).collect { bms ->
                    if (_uiState.value.activeBook?.bookId == book.bookId) {
                        _uiState.update { it.copy(activeBookBookmarks = bms) }
                    }
                }
            }
        }
    }

    /** 读取完整章节；超长章节触发 SQLiteBlobTooBigException 等读库异常时返回 null，由调用方降级。 */
    private suspend fun getChapterOrNull(bookId: Long, chapterIndex: Int): LocalBookChapterEntity? =
        try {
            chapterDao.getChapter(bookId, chapterIndex)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("JoyReadVM", "读取第 $chapterIndex 章失败：${e.javaClass.simpleName} ${e.message}")
            null
        }

    suspend fun loadFullChapter(bookId: Long, chapterIndex: Int): LocalBookChapterEntity? =
        withContext(Dispatchers.IO) {
            chapterDao.getChapter(bookId, chapterIndex)
        }

    suspend fun searchBookFullText(
        bookId: Long,
        chapterIndices: List<Int>,
        keyword: String
    ): List<InBookSearcher.SearchHit> = withContext(Dispatchers.IO) {
        val q = keyword.trim()
        if (q.isEmpty()) return@withContext emptyList()
        val hits = mutableListOf<InBookSearcher.SearchHit>()
        for ((i, idx) in chapterIndices.withIndex()) {
            // 单章超过 CursorWindow 上限（或读库异常）时跳过这一章，而不是让整次检索失败
            val ch = try {
                chapterDao.getChapter(bookId, idx)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("JoyReadVM", "全文检索跳过第 $idx 章：${e.javaClass.simpleName} ${e.message}")
                null
            } ?: continue
            val doc = InBookSearcher.ChapterDoc(ch.chapterIndex, ch.title, ch.startLocator, ch.plainText)
            hits.addAll(InBookSearcher.search(listOf(doc), q))
            if (hits.size >= 80) break
            // 关键词罕见时会把整本书逐章翻一遍（2000 章 = 2000 次单条查询）。
            // 每 20 章让出一次，避免长时间占满 IO 调度器让其它请求全部排队。
            if (i % 20 == 19) kotlinx.coroutines.yield()
        }
        hits
    }

    /**
     * 空书架按需导入内置公版试读书（保持新安装默认空书架，仅在用户主动点击体验时导入）
     */
    fun importPublicSampleBooksOnDemand() {
        launchSafe(Dispatchers.IO) {
            runCatching {
                val userRequestedBooks = ColdStartSeedData.buildInitialBooks().map {
                    it.copy(
                        isPublicSample = false,
                        shelfGroup = "公版经典",
                        updatedAt = System.currentTimeMillis()
                    )
                }
                bookDao.upsertBooks(userRequestedBooks)
                chapterDao.upsertChapters(ColdStartSeedData.buildInitialChapters())
                // 共读圈不再预置示例小组和虚构书友的帖子：共读页只显示用户自己创建或加入的小组
            }.onSuccess {
                showToast("已导入 2 本内置公版精排读物，点击任意封面即可开始阅读")
            }.onFailure { e ->
                // 原来是裸调用，失败只会被 crashGuard 兜成「操作未能完成」，
                // 用户不知道是内置数据写入失败还是别的原因
                android.util.Log.e("JoyRead", "内置公版读物导入失败", e)
                runCatching {
                    com.joyread.android.ui.reader.ReaderDiagnostics.record(
                        "SEED_IMPORT_FAIL",
                        mapOf("type" to e.javaClass.simpleName, "msg" to (e.message ?: "-"))
                    )
                }
                showToast("内置读物导入失败：${e.message ?: e.javaClass.simpleName}")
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
        warmFilter: Float? = null,
        volumeKeyTurn: Boolean? = null
    ) {
        themeName?.let { prefs.readerThemeName = it }
        fontSizeSp?.let { prefs.readerFontSizeSp = it }
        lineHeight?.let { prefs.readerLineHeight = it }
        dyslexia?.let { prefs.readerDyslexia = it }
        warmFilter?.let { prefs.readerWarmFilter = it }
        volumeKeyTurn?.let { prefs.readerVolumeKeyTurn = it }

        _uiState.update {
            it.copy(
                readerThemeName = prefs.readerThemeName,
                readerFontSizeSp = prefs.readerFontSizeSp,
                readerLineHeight = prefs.readerLineHeight,
                readerDyslexia = prefs.readerDyslexia,
                readerWarmFilter = prefs.readerWarmFilter,
                readerVolumeKeyTurn = prefs.readerVolumeKeyTurn
            )
        }
    }

    fun persistReadingProgress(
        book: LocalBookEntity,
        locator: String,
        progressPct: Double,
        chapterIndex: Int
    ) {
        // BUG-22：翻页回调可能非常密集（渲染器已按 1% 节流，这里再兜一层时间窗）。
        // 同一章 1.5 秒内最多落一次盘；换章一定落盘，保证不会丢掉「读到哪一章」。
        // 注意：这个回调可能来自 WebView 的 JS 桥线程，所以用并发容器。
        val now = System.currentTimeMillis()
        val lastWriteAt = lastProgressWriteAt[book.bookId] ?: 0L
        val sameChapter = lastProgressChapter[book.bookId] == chapterIndex
        if (sameChapter && now - lastWriteAt < PROGRESS_WRITE_MIN_INTERVAL_MS) return
        lastProgressWriteAt[book.bookId] = now
        lastProgressChapter[book.bookId] = chapterIndex

        launchSafe(Dispatchers.IO) {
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

            // BUG-04：只有真正读到最后一章末尾才算「已读完」；
            // 自动状态变更只允许「想读 → 在读」，不能覆盖用户手动设置的状态。
            val totalChapters = book.totalChapters.coerceAtLeast(1)
            val atLastChapterEnd = chapterIndex >= totalChapters && clamped >= FINISHED_PROGRESS_PCT
            bookDao.getBookById(book.bookId)?.let { latestBook ->
                val currentStatus = latestBook.readStatus
                val nextStatus = when {
                    currentStatus == "ARCHIVED" -> currentStatus
                    atLastChapterEnd -> "FINISHED"
                    currentStatus == "FINISHED" -> currentStatus
                    currentStatus == "WANT" || currentStatus.isBlank() -> "READING"
                    else -> currentStatus
                }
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

    /**
     * FR-06-3 / BR-25: 真实阅读有效心跳记录（单次空闲超过 180 秒封顶防挂机，EMA 动态收敛个人读速）
     */
    /**
     * @param wordsReadEstimate 这段时间里真实向前读过的正文字数（由阅读器按章节字数与阅读位置计算，不再用读速反推）
     * @param speedSampleCpm 一段连续阅读得出的读速样本（字/分），0 表示本次没有可靠样本
     */
    fun recordReadingHeartbeat(deltaSeconds: Int, wordsReadEstimate: Int, speedSampleCpm: Int = 0) {
        val validSec = deltaSeconds.coerceIn(0, 180)
        if (validSec <= 0) return

        launchSafe(Dispatchers.IO) {
            val today = LocalDate.now().toString()
            // BUG-07：改用数据库原子累加。原先「读当天记录 → 加增量 → 整行写回」在
            // 心跳、番茄钟、复习三处并发执行时会互相覆盖，导致时长和复习数少算。
            statsAndClubDao.ensureDay(today)
            statsAndClubDao.addReading(
                date = today,
                sec = validSec,
                words = wordsReadEstimate.coerceAtLeast(0),
                goalSeconds = prefs.dailyGoalMin * 60
            )

            // 原来用「读速 × 时长」估出字数，再用这个字数反推读速，读速永远停在初始值 300。
            // 现在只接受阅读器按真实阅读位置算出的样本
            if (speedSampleCpm > 0) {
                val updatedCpm = prefs.updateEmaReadingSpeed(speedSampleCpm)
                _uiState.update {
                    it.copy(avgReadingCpm = updatedCpm, readingSpeedSamples = prefs.readingSpeedSamples)
                }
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
        launchSafe(Dispatchers.IO) {
            val today = LocalDate.now().toString()
            // BUG-06：阅读心跳每 15 秒已经在累计时长，番茄钟结束时不能再把整段时长加一遍，
            // 否则用番茄钟读 25 分钟会被记成约 50 分钟。这里只增加专注次数。
            statsAndClubDao.ensureDay(today)
            statsAndClubDao.incrementPomodoro(today)
            statsAndClubDao.refreshGoalAchieved(today, prefs.dailyGoalMin * 60)

            val totalPomos = prefs.totalPomodoros + 1
            prefs.totalPomodoros = totalPomos
            _uiState.update { it.copy(totalPomodoros = totalPomos) }

            if (totalPomos >= 3) {
                unlockBadgeIfNeeded("FOCUS_MASTER")
            }
            showToast("恭喜完成 $clamped 分钟番茄专注！已计入今日专注次数")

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
        launchSafe(Dispatchers.IO) {
            val tags = extractHashTags(noteContent)
            val tagsJson = JSONArray(tags).toString()
            val now = System.currentTimeMillis()

            // BUG-02：编辑已有批注时必须保留原 version。
            // 以前这里新建实体并把 version 固定写成 1，推送时 baseVersion=1，
            // 服务端发现自己的版本大于 1 且内容不同，就判定为并发冲突，每编辑一次多一份冲突副本。
            val existing = existingUuid?.let { annotationDao.getByUuid(it) }
            val base = existing ?: LocalAnnotationEntity(
                annotationUuid = existingUuid ?: UUID.randomUUID().toString(),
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
            val entity = base.copy(
                startLocator = locator,
                endLocator = locator,
                quoteText = quoteText.trim(),
                noteContent = noteContent.trim(),
                color = colorHex,
                tagsJson = tagsJson,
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
        launchSafe(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            // BUG-03：删除也要走仓库写入并入队，否则手机上删掉的划线在 Web 端和其他设备上还在。
            // 这里立刻入队而不是等倒计时结束：用户中途杀掉进程时删除动作不会丢；
            // 撤销会再产生一条 deleted=false 的记录，服务端按时间戳取最新，最终状态仍然正确。
            offlineRepo.softDeleteAnnotationOffline(annotation.annotationUuid, now)
            start5SecondUndoBanner(
                id = "del-anno-${annotation.annotationUuid}",
                message = "已删除一条划线批注",
                onUndo = {
                    offlineRepo.restoreAnnotationOffline(annotation.annotationUuid, System.currentTimeMillis())
                    showToast("已恢复划线批注")
                }
            )
            enqueueBackgroundSyncIfLoggedIn()
        }
    }

    fun addBookmark(bookId: Long, chapterIndex: Int, locator: String, label: String, snippet: String) {
        launchSafe(Dispatchers.IO) {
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
        launchSafe(Dispatchers.IO) {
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

        launchSafe(Dispatchers.IO) {
            try {
                // 1. 若已登录云端，优先尝试真实 SSE 流式调用 /api/v1/ai/chat/stream
                val token = bearerHeaderOrNull()
                val outcome = if (token != null) {
                    tryStreamCloudAiSse(token, book.bookId, chapterIndex, sceneType, quoteText, effectiveQuestion)
                } else {
                    AiStreamOutcome.AUTH_EXPIRED
                }
                if (outcome == AiStreamOutcome.SUCCESS) return@launchSafe

                // BUG-31：降级到本地摘要时必须说清楚原因，不能让用户以为这是 AI 生成的回答
                val notice = when (outcome) {
                    AiStreamOutcome.QUOTA_EXHAUSTED -> "今日 AI 次数已用完，以下为本地摘要（非 AI 生成）"
                    AiStreamOutcome.AUTH_EXPIRED -> "登录已过期，以下为本地摘要（非 AI 生成）"
                    AiStreamOutcome.NETWORK_ERROR -> "当前离线，以下为本地摘要（非 AI 生成）"
                    else -> "云端 AI 暂不可用，以下为本地摘要（非 AI 生成）"
                }

                // 2. 离线 / 未登录 / 网关熔断时：执行本地章节切片 Top-3 RAG 防幻觉检索与打字机输出
                val topOutlines = retrieveLocalTop3Chapters(chapters, chapterIndex, "$quoteText $effectiveQuestion")
                // 超长章节整行读取可能超过 CursorWindow 2MB，读不出来就退回目录投影（含 600 字摘要）
                val topChunks = topOutlines.map { outline ->
                    getChapterOrNull(book.bookId, outline.chapterIndex) ?: outline
                }
                val primary = topChunks.firstOrNull()
                    ?: getChapterOrNull(book.bookId, chapterIndex)
                    ?: chapters.find { it.chapterIndex == chapterIndex }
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
                                citations = citations,
                                notice = notice
                            )
                        )
                    }
                    cursor = nextEnd
                    delay(28L)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                // 原来异常只被 crashGuard 兜成一句「操作未能完成」，AI 面板却一直停在加载中转圈
                android.util.Log.e("JoyReadVM", "AI 伴读失败", e)
                runCatching {
                    com.joyread.android.ui.reader.ReaderDiagnostics.record(
                        "AI_FAIL",
                        mapOf("type" to e.javaClass.simpleName, "msg" to (e.message ?: "-"))
                    )
                }
                _uiState.update {
                    it.copy(
                        aiSession = it.aiSession.copy(
                            loading = false,
                            notice = "生成回答失败，请稍后重试"
                        )
                    )
                }
            }
        }
    }

    /**
     * BUG-41：真正的流式读取。
     * 原来是 `resp.body?.string()` —— 先把整个响应读完再逐段"打字"，长回答会超时中断，
     * 用户也要等全部生成完才看到第一个字。现在按行读 SSE，收到一段刷一段。
     *
     * BUG-31：返回失败原因而不是简单的 true/false，
     * 界面才能区分「次数用完」「登录过期」「离线」，并明确标注本地摘要不是 AI 生成的。
     */
    /** BUG-31 / BUG-41：云端 AI 流的失败原因，用来决定降级时怎么向用户解释。 */
    private enum class AiStreamOutcome { SUCCESS, AUTH_EXPIRED, QUOTA_EXHAUSTED, NETWORK_ERROR, SERVER_ERROR }

    private suspend fun tryStreamCloudAiSse(
        bearerToken: String,
        bookId: Long,
        chapterIndex: Int,
        sceneType: String,
        quoteText: String,
        question: String
    ): AiStreamOutcome {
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
                when {
                    resp.code == 401 -> return AiStreamOutcome.AUTH_EXPIRED
                    resp.code == 402 || resp.code == 429 -> return AiStreamOutcome.QUOTA_EXHAUSTED
                    !resp.isSuccessful -> return AiStreamOutcome.SERVER_ERROR
                }
                val source = resp.body?.source() ?: return AiStreamOutcome.SERVER_ERROR

                var currentEvent = ""
                val answerBuilder = StringBuilder()
                val citations = mutableListOf<String>()

                while (true) {
                    val line = source.readUtf8Line() ?: break
                    if (line.isBlank()) continue
                    when {
                        line.startsWith("event:") -> currentEvent = line.removePrefix("event:").trim()
                        line.startsWith("data:") -> {
                            val payload = line.removePrefix("data:").trim()
                            // 服务端可能推送 [DONE] 结束标记、心跳或半截行（连接中断时
                            // readUtf8Line 会给出不完整的最后一行）。直接 JSONObject()
                            // 会抛 JSONException，把整段对话打断成「操作未能完成」。
                            val json = runCatching { JSONObject(payload) }.getOrNull()
                            if (json == null) continue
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
                                                citations = citations.toList(),
                                                notice = null
                                            )
                                        )
                                    }
                                    // 服务端是逐帧推送的，这里只做很轻的节流，保持打字机观感
                                    delay(25L)
                                }
                                "error" -> return AiStreamOutcome.SERVER_ERROR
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
                if (answerBuilder.isEmpty()) AiStreamOutcome.SERVER_ERROR else AiStreamOutcome.SUCCESS
            }
        } catch (_: IOException) {
            AiStreamOutcome.NETWORK_ERROR
        } catch (_: Exception) {
            AiStreamOutcome.SERVER_ERROR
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
        launchSafe(Dispatchers.IO) {
            // BUG-34：新卡不能一次性全部堆到当天。
            // 服务端默认每天 20 张，这里对齐：超出的新卡顺延到后面几天，每天再放一批。
            val now = System.currentTimeMillis()
            val dueNewCards = reviewCardDao.countDueNewCards(now)
            val deferDays = if (dueNewCards < DAILY_NEW_CARD_LIMIT) {
                0
            } else {
                (dueNewCards / DAILY_NEW_CARD_LIMIT) + 1
            }
            val nextReviewAt = if (deferDays == 0) 0L else now + deferDays * 86_400_000L

            val card = LocalReviewCardEntity(
                // BUG-21：原先用 currentTimeMillis 当主键，配合 REPLACE 写入，
                // 同一毫秒创建的两张卡会互相覆盖。这里用单调递增的种子保证唯一。
                cardId = nextCardId(),
                annotationUuid = annotationUuid,
                bookTitle = bookTitle.ifBlank { "随身笔记" },
                frontPrompt = cleanFront,
                backAnswer = cleanBack,
                easinessFactor = 2.5,
                intervalDays = 0,
                repetitions = 0,
                nextReviewAt = nextReviewAt,
                bookId = bookId,
                cardType = if (cardType.equals("CLOZE", true)) "CLOZE" else "QA",
                status = "NEW"
            )
            reviewCardDao.upsert(card)
            if (deferDays > 0) {
                showToast("今日新卡已达 $DAILY_NEW_CARD_LIMIT 张，这张已顺延到 $deferDays 天后")
            } else {
                showToast("已加入 SM-2 每日记忆闪卡队列")
            }

            bearerHeaderOrNull()?.let { token ->
                try {
                    val resp = cloudApi.createReviewCard(
                        token,
                        CreateCardRequest(bookId, annotationUuid, card.cardType, cleanFront, cleanBack)
                    )
                    // BUG-30：把服务端分配的 uuid 存下来，之后复习评分才能回传
                    val remoteUuid = resp.data?.get("uuid")?.toString()?.takeIf { it.isNotBlank() }
                    if (resp.code == 200 && remoteUuid != null) {
                        reviewCardDao.upsert(card.copy(remoteUuid = remoteUuid))
                    }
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
        // BUG-35：评分后卡片要等数据库回流才从待复习队列消失，这段时间连点会重复评分。
        // 这里按卡片 ID 做 1.5 秒去重，界面同时会立即把卡片移出队列。
        val clickAt = System.currentTimeMillis()
        val lastRatedAt = ratingGuard[card.cardId] ?: 0L
        if (clickAt - lastRatedAt < RATING_DEDUPE_WINDOW_MS) return
        ratingGuard[card.cardId] = clickAt
        com.joyread.android.domain.analytics.LocalAnalytics.log(
            "review_rate", "quality" to quality, "cardId" to card.cardId
        )

        launchSafe(Dispatchers.IO) {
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

            // BUG-07：原子累加，避免与同一时刻的心跳写入互相覆盖
            statsAndClubDao.ensureDay(todayStr)
            statsAndClubDao.incrementCardsReviewed(todayStr)

            // BUG-30：评分结果入队回传服务端；离线时留在队列里，联网后自动补
            card.remoteUuid?.takeIf { it.isNotBlank() }?.let { uuid ->
                offlineRepo.queueReviewSubmit(uuid, quality, durationMs = 4000, nowMillis = now)
                enqueueBackgroundSyncIfLoggedIn()
            }

            unlockBadgeIfNeeded("FIRST_REVIEW")
        }
    }

    fun deleteFlashcard(cardId: Long) {
        launchSafe(Dispatchers.IO) {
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
        launchSafe(Dispatchers.IO) {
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
            showToast("请输入书友分享给你的共读邀请码")
            return
        }
        launchSafe(Dispatchers.IO) {
            val local = statsAndClubDao.getClubByCode(code)
            if (local != null) {
                statsAndClubDao.upsertClub(local.copy(joined = true))
                showToast("已加入共读小组：${local.name}")
                return@launchSafe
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
                        return@launchSafe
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
        launchSafe(Dispatchers.IO) {
            val book = bookDao.getBookById(club.bookId)
            val totalCh = (book?.totalChapters ?: 4).coerceAtLeast(1)
            val safeCh = chapterIndex.coerceIn(1, totalCh)
            val unlockPct = ((safeCh.toDouble() / totalCh.toDouble()) * 100.0).coerceIn(1.0, 100.0)

            // BUG-39：先按「发送中」入库，投递结果再回写状态。
            // 以前是先写本地再调服务端、异常被吞掉，帖子只存在于本机，其他书友永远看不到。
            val postId = statsAndClubDao.insertClubPost(
                LocalClubPostEntity(
                    clubId = club.clubId,
                    bookId = club.bookId,
                    bookTitle = club.bookTitle,
                    authorName = prefs.userNickname,
                    unlockChapterIndex = safeCh,
                    unlockProgressPct = unlockPct,
                    quoteText = quoteText.trim(),
                    content = cleanContent,
                    isSelfPost = true,
                    deliveryStatus = "PENDING"
                )
            )
            unlockBadgeIfNeeded("CLUB_HOST")

            val token = bearerHeaderOrNull()
            if (token == null) {
                statsAndClubDao.updatePostDelivery(postId, "FAILED")
                showToast("已保存到本机；登录后会随同步补发")
                return@launchSafe
            }
            try {
                val resp = cloudApi.publishClubPost(
                    token,
                    club.clubId,
                    PublishClubPostRequest(quoteText.trim(), cleanContent, safeCh)
                )
                if (resp.code == 200) {
                    statsAndClubDao.updatePostDelivery(postId, "SENT")
                    showToast("已发布第 $safeCh 章想法（未读至该章的书友将自动受防剧透保护）")
                } else {
                    statsAndClubDao.updatePostDelivery(postId, "FAILED")
                    showToast("发送失败，已保存在本机，可点「重试」再发", ToastLevel.ERROR)
                }
            } catch (_: Exception) {
                statsAndClubDao.updatePostDelivery(postId, "FAILED")
                showToast("网络不可用，想法已保存在本机，可稍后重试", ToastLevel.WARNING)
            }
        }
    }

    /** BUG-39：重新投递一条发送失败的共读想法。 */
    fun retryClubPost(post: LocalClubPostEntity) {
        launchSafe(Dispatchers.IO) {
            val token = bearerHeaderOrNull()
            if (token == null) {
                showToast("请先登录后再重试", ToastLevel.WARNING)
                return@launchSafe
            }
            statsAndClubDao.updatePostDelivery(post.postId, "PENDING")
            try {
                val resp = cloudApi.publishClubPost(
                    token,
                    post.clubId,
                    PublishClubPostRequest(post.quoteText, post.content, post.unlockChapterIndex)
                )
                if (resp.code == 200) {
                    statsAndClubDao.updatePostDelivery(post.postId, "SENT")
                    showToast("已重新发送成功")
                } else {
                    statsAndClubDao.updatePostDelivery(post.postId, "FAILED")
                    showToast("重试失败，请稍后再试", ToastLevel.ERROR)
                }
            } catch (_: Exception) {
                statsAndClubDao.updatePostDelivery(post.postId, "FAILED")
                showToast("网络不可用，稍后会自动重试")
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
        launchSafe(Dispatchers.IO) {
            val yesterday = LocalDate.now().minusDays(1).toString()
            val stat = statsAndClubDao.getDailyStat(yesterday) ?: LocalDailyStatEntity(date = yesterday)
            if (stat.goalAchieved || stat.usedStreakFreeze) {
                showToast("昨日已达标或已受保护，无需消耗连胜保护卡")
                return@launchSafe
            }
            // 没有可保护的连胜（前天及之前没有连续达标）时不允许用卡，避免白白浪费
            val streakBeforeYesterday = Companion.calculateStreakDays(
                statsAndClubDao.getAllDailyStats(),
                LocalDate.now().minusDays(1)
            )
            if (streakBeforeYesterday == 0) {
                showToast("当前没有需要保护的连胜记录，保护卡已为你保留")
                return@launchSafe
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
        launchSafe(Dispatchers.IO) {
            if (bearerHeaderOrNull() == null) {
                showToast("当前为离线本地模式，登录云端账号后即可跨端同步")
                return@launchSafe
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
            val flush = offlineRepo.flushPendingQueue(token)
            // 令牌彻底过期：Authenticator 已尝试刷新，等用户重新登录即可
            if (flush.authExpired) return false
            offlineRepo.pullRemoteDelta(token, uid)
            val shelfResp = cloudApi.listBookshelf(token, deleted = false)
            if (shelfResp.code == 200 && shelfResp.data != null) {
                for (rb in shelfResp.data) {
                    val local = bookDao.getBookById(rb.bookId) ?: bookDao.getBookByRemoteId(rb.bookId)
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
                                shortReview = rb.shortReview.orEmpty(),
                                // BUG-26：云端书架拉下来的书直接建立 ID 映射
                                remoteBookId = rb.bookId
                            )
                        )
                    } else if (local.remoteBookId != rb.bookId) {
                        bookDao.upsertBook(local.copy(remoteBookId = rb.bookId))
                    }
                }
            }
            !flush.networkError
        } catch (_: Exception) {
            false
        }
    }

    /** BUG-01：把被放弃的同步记录重新排队，让用户有手动补救的机会。 */
    fun retryDeadSync() {
        launchSafe(Dispatchers.IO) {
            offlineRepo.retryDeadItems()
            showToast("已把未同步的改动重新排队，联网后会自动补传")
            syncWithCloudNowInternal()
        }
    }

    /**
     * A3：导出阅读器诊断日志（纯文本）。
     * 日志只在本机生成，导出动作由用户主动触发，不上传任何服务器。
     */
    fun exportDiagnosticsToUri(targetUri: Uri) {
        launchSafe(Dispatchers.IO) {
            try {
                val text = com.joyread.android.ui.reader.ReaderDiagnostics.buildExportText()
                appContext.contentResolver.openOutputStream(targetUri)?.use { out ->
                    out.write(text.toByteArray(StandardCharsets.UTF_8))
                }
                showToast("诊断日志已导出")
            } catch (_: Exception) {
                showToast("导出诊断日志失败，请重试")
            }
        }
    }

    fun openQuoteCardWorkshop(payload: QuoteSharePayload) {        _uiState.update { it.copy(activeQuoteShare = payload) }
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
        launchSafe(Dispatchers.IO) {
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
        // H2：Worker 不再接收令牌，改为执行时读取最新令牌，避免旧令牌随退避重试一起过期
        if (prefs.userId > 0L && prefs.accessToken.isNotBlank()) {
            SyncWorker.enqueueConnectedSync(appContext, prefs.userId)
        }
    }

    private fun bearerHeaderOrNull(): String? = tokenStore.bearerOrNull()

    companion object {
        private val TAG_REGEX = Regex("#([\\p{IsHan}A-Za-z0-9_\\-]{1,24})")
        private val WIKI_LINK_REGEX = Regex("\\[\\[([^\\]]{1,40})]]")

        /** 与服务端 AuthService 一致的密码规则：8–32 位，且同时包含字母和数字（BUG-40）。 */
        private val PASSWORD_RULE = Regex("^(?=.*[A-Za-z])(?=.*\\d).{8,32}$")

        /** 只有读到最后一章且章内位置超过该百分比，才判定为「已读完」。 */
        private const val FINISHED_PROGRESS_PCT = 99.0

        /** BUG-22：同一章内两次进度落盘的最小间隔。 */
        private const val PROGRESS_WRITE_MIN_INTERVAL_MS = 1500L

        /** A4：单个导入文件的体积上限。 */
        private const val MAX_IMPORT_BYTES = 100L * 1024 * 1024

        /** BUG-35：同一张卡在这段时间内的重复评分只算一次。 */
        private const val RATING_DEDUPE_WINDOW_MS = 1500L

        /** BUG-34：每日新卡上限（与服务端默认值一致）。 */
        private const val DAILY_NEW_CARD_LIMIT = 20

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
            // 今天还没达标不算断签，从昨天开始往回数
            if (byDate[cursor.toString()]?.goalAchieved != true) {
                cursor = cursor.minusDays(1)
            }
            // 只有真正达标的日子计入天数；用保护卡保护的日子只负责把前后连起来，本身不算 1 天。
            // 原来保护日也 +1，一张卡就能在没有任何阅读的情况下凭空造出 1 天连胜。
            while (true) {
                val st = byDate[cursor.toString()] ?: break
                when {
                    st.goalAchieved -> streak++
                    st.usedStreakFreeze -> Unit
                    else -> break
                }
                cursor = cursor.minusDays(1)
            }
            return streak
        }
    }
}
