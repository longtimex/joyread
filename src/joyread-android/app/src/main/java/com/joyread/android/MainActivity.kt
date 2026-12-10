package com.joyread.android

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import com.joyread.android.ui.JoyReadViewModel
import com.joyread.android.ui.QuoteSharePayload
import com.joyread.android.ui.bookshelf.BookshelfScreen
import com.joyread.android.ui.club.ClubScreen
import com.joyread.android.ui.compliance.AuthAccountScreenModal
import com.joyread.android.ui.compliance.PrivacyConsentGateDialog
import com.joyread.android.ui.compliance.QuoteCardWorkshopDialog
import com.joyread.android.ui.reader.ReaderScreen
import com.joyread.android.ui.review.ReviewScreen
import com.joyread.android.ui.stats.ProfileStatsScreen
import com.joyread.android.ui.theme.JoyReadTheme
import com.joyread.android.ui.widget.JoyReadWidgetProvider
import dagger.hilt.android.AndroidEntryPoint
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.foundation.layout.widthIn
import com.joyread.android.ui.theme.JoyReadAdaptive
import androidx.compose.ui.text.style.TextOverflow

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val resumeBookIdState = mutableLongStateOf(-1L)
    private lateinit var viewModel: JoyReadViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        // C2：必须在 super.onCreate 之前安装，闪屏才能接管首帧
        val splash = installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // 数据没就绪前保持闪屏，避免先闪一屏空书架再跳出内容
        splash.setKeepOnScreenCondition {
            !::viewModel.isInitialized || !viewModel.uiState.value.initialized
        }
        viewModel = ViewModelProvider(this)[JoyReadViewModel::class.java]
        resumeBookIdState.longValue =
            intent?.getLongExtra(JoyReadWidgetProvider.EXTRA_RESUME_BOOK_ID, -1L) ?: -1L

        setContent {
            JoyReadTheme {
                // Android 13+ 通知权限：导入与同步的进度/结果都靠通知呈现，
                // 未授权时用户在通知栏看不到任何反馈，会误判为「导入没反应」。
                // 拒绝也不阻断主流程，仅少了提示。
                val notifCtx = LocalContext.current
                val notifPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { /* 授权结果不影响业务逻辑 */ }
                LaunchedEffect(Unit) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(
                            notifCtx,
                            Manifest.permission.POST_NOTIFICATIONS
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }

                JoyReadAppShell(
                    viewModel = viewModel,
                    initialResumeBookId = resumeBookIdState.longValue,
                    // BUG-11：消费完把一次性事件复位，否则第二次点小组件传入同一个 bookId，
                    // 值没变化就不会触发 LaunchedEffect，书打不开。
                    onResumeBookConsumed = { resumeBookIdState.longValue = -1L },
                    onExitApp = { finish() }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // BUG-10：系统分享可能发生在应用退到后台的时候，这里补消费一次残留的分享队列
        viewModel.consumePendingSharedClips()
        // BUG-16：回到前台重新判断哪些闪卡到期了
        viewModel.refreshDueCards()
        // 后台导入若失败而通知被拒，这里补一次应用内提示
        viewModel.consumeImportFailureNotice()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val bookId = intent.getLongExtra(JoyReadWidgetProvider.EXTRA_RESUME_BOOK_ID, -1L)
        if (bookId > 0L) {
            resumeBookIdState.longValue = bookId
        }
    }
}

private data class NavTabSpec(
    val label: String,
    @DrawableRes val iconRes: Int
)

@Composable
fun JoyReadAppShell(
    viewModel: JoyReadViewModel,
    initialResumeBookId: Long = -1L,
    onResumeBookConsumed: () -> Unit = {},
    onExitApp: () -> Unit = {}
) {
    // D10：Composable 里没有隐式 Context，发邮件/跳系统页面前先拿一个
    val shellContext = androidx.compose.ui.platform.LocalContext.current
    val state by viewModel.uiState.collectAsState()
    var selectedTab by remember { mutableIntStateOf(0) }

    // Android 官方系统文档选择器（SAF：免全局存储权限导入本地 EPUB / PDF / TXT）
    val openBookFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importLocalBookFromUri(uri)
        }
    }

    // Android 官方系统创建文件器（导出真实 .zip 个人全量数据主权归档包）
    val exportZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            viewModel.exportFullZipArchiveToUri(uri)
        }
    }

    // A3：导出阅读器诊断日志
    val exportDiagnosticsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            viewModel.exportDiagnosticsToUri(uri)
        }
    }

    // 桌面小组件一键直达上次阅读书籍
    LaunchedEffect(initialResumeBookId, state.initialized, state.privacyAccepted) {
        if (state.initialized && state.privacyAccepted && initialResumeBookId > 0L) {
            viewModel.openBookById(initialResumeBookId)
            // BUG-11：处理完立刻复位成一次性事件
            onResumeBookConsumed()
        }
    }

    // 1. 应用商店合规首屏拦截：《隐私政策》与《用户服务协议》明示同意门禁
    if (!state.privacyAccepted) {
        Box(modifier = Modifier.fillMaxSize()) {
            PrivacyConsentGateDialog(
                onAccept = { viewModel.acceptPrivacyPolicy() },
                onDeclineExit = onExitApp
            )
        }
        return
    }

    // 2. 登录 / 注册 / 自建云地址 / 3 分钟免登录离线冷启动引导页
    if (state.showAuthScreen) {
        Box(modifier = Modifier.fillMaxSize()) {
            AuthAccountScreenModal(
                serverUrl = state.serverBaseUrl,
                busy = state.authBusy,
                onLogin = { email, pwd -> viewModel.login(email, pwd) },
                onRegister = { email, nick, pwd -> viewModel.register(email, nick, pwd) },
                onSaveServerUrl = { url -> viewModel.updateServerBaseUrl(url) },
                onContinueOfflineGuest = { viewModel.enterOfflineGuestMode() }
            )
            GlobalFeedbackOverlay(
                toastMessage = state.toastMessage,
                undoBanner = state.undoBanner,
                onUndo = { viewModel.triggerUndo() }
            )
        }
        return
    }

    // 3. 全屏多格式沉浸阅读器
    val activeBook = state.activeBook
    if (activeBook != null) {
        val savedProg = state.progressByBookId[activeBook.bookId]
        val initLocator = savedProg?.locator ?: when (activeBook.format.uppercase(Locale.ROOT)) {
            "PDF" -> "pdf:p=1:y=0.00"
            "TXT" -> "txt:c=1:o=0"
            else -> "epubcfi(/6/4[ch01]!/4/2/1:0)"
        }
        Box(modifier = Modifier.fillMaxSize()) {
            ReaderScreen(
                bookId = activeBook.bookId,
                bookTitle = activeBook.title,
                initialLocator = initLocator,
                onProgressPersist = { loc, pct, chIdx ->
                    viewModel.persistReadingProgress(activeBook, loc, pct, chIdx)
                },
                onBack = { viewModel.closeReader() },
                book = activeBook,
                initialProgressPct = savedProg?.progressPct ?: 0.0,
                chapters = state.activeBookChapters,
                annotations = state.activeBookAnnotations,
                bookmarks = state.activeBookBookmarks,
                avgReadingCpm = state.avgReadingCpm,
                show72hRecap = state.show72hRecapBanner,
                onDismiss72hRecap = { viewModel.toggle72hRecapBanner(false) },
                onOpen72hRecap = { viewModel.toggle72hRecapBanner(true) },
                savedThemeName = state.readerThemeName,
                savedFontSizeSp = state.readerFontSizeSp,
                savedLineHeight = state.readerLineHeight,
                savedDyslexia = state.readerDyslexia,
                savedWarmFilter = state.readerWarmFilter,
                volumeKeyTurn = state.readerVolumeKeyTurn,
                onToggleVolumeKeyTurn = { viewModel.saveReaderPreference(volumeKeyTurn = it) },
                onSavePreference = { theme, font, lh, dys, warm ->
                    viewModel.saveReaderPreference(theme, font, lh, dys, warm)
                },
                onSaveAnnotation = { chIdx, loc, quote, note, color, uuid ->
                    viewModel.saveAnnotation(activeBook.bookId, chIdx, loc, quote, note, color, uuid)
                },
                onDeleteAnnotation = { viewModel.softDeleteAnnotationWithUndo(it) },
                onCreateCardFromQuote = { cardType, front, back, annoUuid ->
                    viewModel.createFlashcard(activeBook.bookId, activeBook.title, cardType, front, back, annoUuid)
                },
                onShareQuoteCard = { quote, note ->
                    viewModel.openQuoteCardWorkshop(
                        QuoteSharePayload(
                            quoteText = quote,
                            noteText = note,
                            bookTitle = activeBook.title,
                            author = activeBook.author
                        )
                    )
                },
                onAddBookmark = { chIdx, loc, label, snippet ->
                    viewModel.addBookmark(activeBook.bookId, chIdx, loc, label, snippet)
                },
                onRemoveBookmark = { viewModel.removeBookmark(it) },
                onReadingHeartbeat = { sec, words, speed ->
                    viewModel.recordReadingHeartbeat(sec, words, speed)
                },
                onPomodoroComplete = { mins ->
                    viewModel.recordPomodoroCompleted(mins)
                },
                aiSession = state.aiSession,
                onAskAi = { chIdx, scene, quote, question ->
                    viewModel.askAiCompanion(activeBook, chIdx, scene, quote, question)
                },
                onLoadFullChapter = { chIdx ->
                    viewModel.loadFullChapter(activeBook.bookId, chIdx)
                },
                onSearchFullBook = { kw ->
                    val indices = state.activeBookChapters.map { it.chapterIndex }
                    viewModel.searchBookFullText(activeBook.bookId, indices, kw)
                }
            )

            GlobalFeedbackOverlay(
                toastMessage = state.toastMessage,
                undoBanner = state.undoBanner,
                onUndo = { viewModel.triggerUndo() }
            )
        }

        state.activeQuoteShare?.let { payload ->
            QuoteCardWorkshopDialog(
                payload = payload,
                onDismiss = { viewModel.closeQuoteCardWorkshop() },
                onSavedFeedback = { msg -> viewModel.showToast(msg) }
            )
        }
        return
    }

    // 4. 主界面 4 Tab 导航外壳
    val tabs = remember {
        listOf(
            NavTabSpec("书架", R.drawable.ic_nav_bookshelf),
            NavTabSpec("复习", R.drawable.ic_nav_review),
            NavTabSpec("共读", R.drawable.ic_nav_club),
            NavTabSpec("我的", R.drawable.ic_nav_profile)
        )
    }
    val dueCount = state.dueCards.size

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                Column {
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
                    )
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp
                    ) {
                        tabs.forEachIndexed { idx, tab ->
                            val isSelected = selectedTab == idx
                            val iconScale by animateFloatAsState(
                                targetValue = if (isSelected) 1.08f else 0.96f,
                                animationSpec = tween(durationMillis = 180),
                                label = "navIconScale"
                            )
                            NavigationBarItem(
                                selected = isSelected,
                                onClick = { selectedTab = idx },
                                icon = {
                                    if (idx == 1 && dueCount > 0) {
                                        BadgedBox(
                                            badge = {
                                                Badge(
                                                    containerColor = MaterialTheme.colorScheme.secondary,
                                                    contentColor = MaterialTheme.colorScheme.onSecondary
                                                ) {
                                                    Text(dueCount.toString())
                                                }
                                            }
                                        ) {
                                            Icon(
                                                painter = painterResource(id = tab.iconRes),
                                                contentDescription = tab.label,
                                                modifier = Modifier
                                                    .size(22.dp)
                                                    .scale(iconScale)
                                            )
                                        }
                                    } else {
                                        Icon(
                                            painter = painterResource(id = tab.iconRes),
                                            contentDescription = tab.label,
                                            modifier = Modifier
                                                .size(22.dp)
                                                .scale(iconScale)
                                        )
                                    }
                                },
                                label = {
                                    Text(
                                        text = tab.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                        }
                    }
                }
            }
        ) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                Crossfade(
                    targetState = selectedTab,
                    // 平板 / 横屏下内容区限宽居中，避免卡片和按钮被拉满整个屏幕
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .widthIn(max = JoyReadAdaptive.contentMaxWidth)
                        .fillMaxSize(),
                    animationSpec = tween(durationMillis = 220),
                    label = "mainTabCrossfade"
                ) { currentTab ->
                when (currentTab) {
                    0 -> BookshelfScreen(
                        books = state.books,
                        onOpenBook = { viewModel.openBook(it) },
                        progressEntities = state.progressByBookId,
                        deletedBooks = state.deletedBooks,
                        allAnnotations = state.allAnnotations,
                        onImportLocalFile = {
                            openBookFileLauncher.launch(
                                arrayOf(
                                    "application/epub+zip",
                                    "application/pdf",
                                    "text/plain",
                                    "application/octet-stream",
                                    "*/*"
                                )
                            )
                        },
                        onClipWebUrl = { url, content -> viewModel.clipWebArticle(url, content) },
                        onTogglePin = { viewModel.toggleBookPinned(it) },
                        onUpdateMeta = { book, group, status, rating, review ->
                            viewModel.updateBookShelfMeta(book, group, status, rating, review)
                        },
                        onSoftDeleteBook = { viewModel.softDeleteBookWithUndo(it) },
                        onRestoreDeletedBook = { viewModel.restoreBookFromRecycleBin(it) },
                        onPermanentDeleteBook = { viewModel.permanentlyDeleteBook(it) },
                        onImportBuiltInSamples = { viewModel.importPublicSampleBooksOnDemand() }
                    )

                    1 -> {
                        val (graphNodes, graphEdges) = remember(state.allAnnotations, state.books) {
                            viewModel.buildKnowledgeGraph()
                        }
                        ReviewScreen(
                            dueCards = state.dueCards,
                            onCardRated = { card, q, res -> viewModel.submitFlashcardRating(card, q, res) },
                            allCards = state.allCards,
                            allAnnotations = state.allAnnotations,
                            books = state.books,
                            retentionRatePct = state.retentionRatePct,
                            reviewedTotalCount = state.reviewLogs.size,
                            graphNodes = graphNodes,
                            graphEdges = graphEdges,
                            onCreateCard = { bId, bTitle, type, front, back ->
                                viewModel.createFlashcard(bId, bTitle, type, front, back)
                            },
                            onDeleteCard = { viewModel.deleteFlashcard(it) },
                            onDeleteAnnotation = { viewModel.softDeleteAnnotationWithUndo(it) },
                            onShareQuote = { payload -> viewModel.openQuoteCardWorkshop(payload) },
                            onExportMarkdownText = { viewModel.buildMarkdownExportText(null) }
                        )
                    }

                    2 -> ClubScreen(
                        clubs = state.clubs,
                        clubPosts = state.clubPosts,
                        books = state.books,
                        progressByBookId = state.progressByBookId,
                        onCreateClub = { book, name, desc, guard ->
                            viewModel.createReadingClub(book, name, desc, guard)
                        },
                        onJoinClub = { code -> viewModel.joinClubByCode(code) },
                        onPublishPost = { club, chIdx, quote, content ->
                            viewModel.publishClubPost(club, chIdx, quote, content)
                        },
                        onRetryPost = { post -> viewModel.retryClubPost(post) }
                    )

                    else -> ProfileStatsScreen(
                        streakDays = state.streakDays,
                        freezeCards = state.streakFreezeCards,
                        emaCpm = state.avgReadingCpm,
                        // 至少 3 段真实阅读样本才显示读速，之前显示「测算中」
                        readingSpeedMeasured = state.readingSpeedSamples >= 3,
                        pendingSyncCount = state.pendingSyncCount,
                        onManualSync = { viewModel.syncWithCloudNow() },
                        deadSyncCount = state.deadSyncCount,
                        onRetryDeadSync = { viewModel.retryDeadSync() },
                        todayDurationSeconds = state.todayDurationSeconds,
                        totalDurationSeconds = state.totalDurationSeconds,
                        totalWordsRead = state.totalWordsRead,
                        dailyGoalMin = state.dailyGoalMin,
                        onUpdateDailyGoal = { viewModel.updateDailyGoalMinutes(it) },
                        dailyStats = state.dailyStats,
                        badges = state.badges,
                        onUseFreezeCard = { viewModel.useStreakFreezeForYesterday() },
                        onExportZipArchive = {
                            val dateTag = SimpleDateFormat("yyyyMMdd", Locale.CHINA).format(Date())
                            exportZipLauncher.launch("JoyRead_Archive_$dateTag.zip")
                        },
                        onExportDiagnostics = {
                            val dateTag = SimpleDateFormat("yyyyMMdd_HHmm", Locale.CHINA).format(Date())
                            exportDiagnosticsLauncher.launch("JoyRead_Diagnostics_$dateTag.txt")
                        },
                        onSendFeedback = {
                            // D10：把机型和版本带上，用户不用手打
                            val body = buildString {
                                appendLine("请描述你遇到的问题或建议：")
                                appendLine()
                                appendLine("---------- 以下信息会自动附上 ----------")
                                appendLine("应用版本：${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                                appendLine("Android：${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})")
                                appendLine("机型：${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
                            }
                            val intent = android.content.Intent(android.content.Intent.ACTION_SENDTO).apply {
                                data = android.net.Uri.parse("mailto:feedback@joyread.app")
                                putExtra(android.content.Intent.EXTRA_SUBJECT, "悦读云反馈 v${BuildConfig.VERSION_NAME}")
                                putExtra(android.content.Intent.EXTRA_TEXT, body)
                            }
                            runCatching { shellContext.startActivity(intent) }
                                .onFailure { viewModel.showToast("未找到邮件应用，可截图后手动反馈", com.joyread.android.ui.ToastLevel.WARNING) }
                        },
                        onOpenQuoteWorkshop = {
                            val latestNote = state.allAnnotations.firstOrNull()
                            val refBook = state.books.find { it.bookId == latestNote?.bookId }
                                ?: state.books.firstOrNull()
                            viewModel.openQuoteCardWorkshop(
                                QuoteSharePayload(
                                    quoteText = latestNote?.quoteText?.ifBlank { null }
                                        ?: "只有用心才能看得清，本质的东西用眼睛是看不见的。",
                                    noteText = latestNote?.noteContent.orEmpty(),
                                    bookTitle = refBook?.title ?: "小王子",
                                    author = refBook?.author ?: "圣-埃克苏佩里"
                                )
                            )
                        },
                        isLoggedIn = state.isLoggedIn,
                        userNickname = state.userNickname,
                        userEmail = state.userEmail,
                        serverBaseUrl = state.serverBaseUrl,
                        onlineDevices = state.onlineDevices,
                        onOpenAuth = { viewModel.openAuthScreen() },
                        onLogout = { viewModel.logout() },
                        onRefreshDevices = { viewModel.refreshOnlineDevices() },
                        onRevokeDevice = { viewModel.revokeOnlineDevice(it) },
                        onUpdateServerUrl = { viewModel.updateServerBaseUrl(it) },
                        onResetAllData = { viewModel.resetAllDataToInitialBaseline() }
                    )
                }
                }
            }
        }

        GlobalFeedbackOverlay(
            toastMessage = state.toastMessage,
            undoBanner = state.undoBanner,
            onUndo = { viewModel.triggerUndo() },
            bottomOffsetDp = 88,
            toastLevel = state.toastLevel
        )
    }

    state.activeQuoteShare?.let { payload ->
        QuoteCardWorkshopDialog(
            payload = payload,
            onDismiss = { viewModel.closeQuoteCardWorkshop() },
            onSavedFeedback = { msg -> viewModel.showToast(msg) }
        )
    }
}

/**
 * 全局轻提示与 UX-02 5 秒误操作乐观撤销提示条（Undo Safety Net）
 */
@Composable
private fun GlobalFeedbackOverlay(
    toastMessage: String?,
    undoBanner: com.joyread.android.ui.UndoBannerState?,
    onUndo: () -> Unit,
    bottomOffsetDp: Int = 24,
    /** D3：提示级别，决定底色与图标 */
    toastLevel: com.joyread.android.ui.ToastLevel = com.joyread.android.ui.ToastLevel.INFO
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = bottomOffsetDp.dp),
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            AnimatedVisibility(
                visible = undoBanner != null,
                enter = slideInVertically(initialOffsetY = { it / 2 }) + fadeIn(tween(180)),
                exit = slideOutVertically(targetOffsetY = { it / 2 }) + fadeOut(tween(160))
            ) {
                undoBanner?.let { banner ->
                    val ratio = (banner.secondsLeft / 5f).coerceIn(0f, 1f)
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF0F1E2E)),
                        border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.14f)),
                        elevation = CardDefaults.cardElevation(defaultElevation = 10.dp)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = banner.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = onUndo) {
                                    Text(
                                        text = "撤销 (${banner.secondsLeft}s)",
                                        color = Color(0xFFFBBF24),
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            LinearProgressIndicator(
                                progress = { ratio },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(2.5.dp),
                                color = Color(0xFFFBBF24),
                                trackColor = Color.White.copy(alpha = 0.12f),
                                strokeCap = StrokeCap.Round
                            )
                        }
                    }
                }
            }
            // BUG-20：原来是 else if，撤销横幅一出现，提示就被整个隐藏掉。
            // 现在两者各占一行同时显示：横幅在上、提示在下。
            AnimatedVisibility(
                visible = toastMessage != null,
                enter = slideInVertically(initialOffsetY = { it / 2 }) + fadeIn(tween(180)),
                exit = slideOutVertically(targetOffsetY = { it / 2 }) + fadeOut(tween(160))
            ) {
                toastMessage?.let { msg ->
                    // D3：按级别着色，错误一眼能认出来
                    val (bgColor, fgColor, dotColor) = when (toastLevel) {
                        com.joyread.android.ui.ToastLevel.ERROR -> Triple(Color(0xFF7F1D1D), Color(0xFFFEE2E2), Color(0xFFF87171))
                        com.joyread.android.ui.ToastLevel.WARNING -> Triple(Color(0xFF78350F), Color(0xFFFEF3C7), Color(0xFFFBBF24))
                        com.joyread.android.ui.ToastLevel.SUCCESS -> Triple(Color(0xFF064E3B), Color(0xFFD1FAE5), Color(0xFF34D399))
                        com.joyread.android.ui.ToastLevel.INFO -> Triple(Color(0xFF0F292A), Color(0xFFCCFBF1), Color(0xFF2DD4BF))
                    }
                    Card(
                        shape = RoundedCornerShape(999.dp),
                        colors = CardDefaults.cardColors(containerColor = bgColor),
                        border = BorderStroke(0.75.dp, dotColor.copy(alpha = 0.35f)),
                        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                            )
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.labelMedium,
                                color = fgColor
                            )
                        }
                    }
                }
            }
        }
    }
}
