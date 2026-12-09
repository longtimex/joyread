package com.joyread.android.ui.reader

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.view.KeyEvent
import android.view.ViewGroup
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.joyread.android.R
import com.joyread.android.data.local.LocalAnnotationEntity
import com.joyread.android.data.local.LocalBookChapterEntity
import com.joyread.android.data.local.LocalBookEntity
import com.joyread.android.data.local.LocalBookmarkEntity
import com.joyread.android.domain.audio.AmbienceAudioEngine
import com.joyread.android.domain.audio.AmbiencePreset
import com.joyread.android.domain.focus.PomodoroTimerEngine
import com.joyread.android.domain.search.InBookSearcher
import com.joyread.android.ui.AiCompanionSessionUi
import com.joyread.android.ui.theme.JoyReadPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/**
 * BUG-13：渲染器就绪看门狗的等待时长。
 * 3 秒太短 —— 低端机首次初始化 WebView 内核经常要 5 秒以上，一进来就被判死，
 * 于是“降级”变成了默认体验。放宽到 8 秒，配合「隐藏而非移除」的兜底策略。
 */
private const val WEBVIEW_READY_TIMEOUT_MS = 8_000L

/** BUG-17：PDF 页面位图缓存上限（当前页 + 前后各一页 + 1 页余量） */
private const val MAX_CACHED_PDF_PAGES = 4

enum class AndroidReaderTheme(
    val label: String,
    val bgHex: String,
    val fgHex: String,
    val swatchColor: Color,
    val chromeBg: Color,
    val chromeFg: Color
) {
    PAPER(
        label = "宣纸米白",
        bgHex = "#FAF7F0",
        fgHex = "#2C241E",
        swatchColor = Color(0xFFFAF7F0),
        chromeBg = Color(0xFFFDFBF7),
        chromeFg = Color(0xFF231D18)
    ),
    DAY(
        label = "纯净日间",
        bgHex = "#FFFFFF",
        fgHex = "#0F172A",
        swatchColor = Color(0xFFFFFFFF),
        chromeBg = Color(0xFFFFFFFF),
        chromeFg = Color(0xFF0F172A)
    ),
    SEPIA(
        label = "古典羊皮",
        bgHex = "#F4EBD0",
        fgHex = "#3B2F23",
        swatchColor = Color(0xFFF4EBD0),
        chromeBg = Color(0xFFF7F0DC),
        chromeFg = Color(0xFF3B2F23)
    ),
    OLED(
        label = "OLED 纯黑",
        bgHex = "#000000",
        fgHex = "#D1D5DB",
        swatchColor = Color(0xFF0B0F17),
        chromeBg = Color(0xFF121822),
        chromeFg = Color(0xFFE5E7EB)
    );

    companion object {
        fun fromName(name: String): AndroidReaderTheme =
            entries.find { it.name.equals(name, ignoreCase = true) } ?: PAPER
    }
}

/**
 * Android 全功能多格式沉浸式阅读器（完整实现 FR-03 / FR-05 / UX-01 / UX-03 / 创新点一~六）
 * - 支持 EPUB / TXT / 剪藏 HTML 混合排版 + 原生 PdfRenderer 高清 PDF 版式分页；
 * - 支持目录/书签/本书笔记三合一抽屉、书内全文检索（InBookSearcher）、学术脚注悬浮预览；
 * - 支持 72h 跨天前情回顾卡片、个人平滑读速自适应剩余时间估算、BR-25 真实防挂机阅读心跳；
 * - 支持 4 色高亮、#标签 与 [[双链]] 批注、一键转存 QA/CLOZE 闪卡、生成书摘金句图；
 * - 支持锁屏 TTS 语音听书服务与 4 组本地合成白噪音智能互斥、番茄专注计时及 45 分钟护眼提醒。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ReaderScreen(
    bookId: Long,
    bookTitle: String,
    initialLocator: String,
    onProgressPersist: (locator: String, pct: Double, chapterIdx: Int) -> Unit,
    onBack: () -> Unit,
    book: LocalBookEntity? = null,
    initialProgressPct: Double = 0.0,
    chapters: List<LocalBookChapterEntity> = emptyList(),
    annotations: List<LocalAnnotationEntity> = emptyList(),
    bookmarks: List<LocalBookmarkEntity> = emptyList(),
    avgReadingCpm: Int = 300,
    show72hRecap: Boolean = false,
    onDismiss72hRecap: () -> Unit = {},
    onOpen72hRecap: () -> Unit = {},
    savedThemeName: String = "PAPER",
    savedFontSizeSp: Int = 18,
    savedLineHeight: Float = 1.88f,
    savedDyslexia: Boolean = false,
    savedWarmFilter: Float = 0f,
    /** BUG-12：音量键翻页开关（默认开启） */
    volumeKeyTurn: Boolean = true,
    onToggleVolumeKeyTurn: (Boolean) -> Unit = {},
    onSavePreference: (String?, Int?, Float?, Boolean?, Float?) -> Unit = { _, _, _, _, _ -> },
    onSaveAnnotation: (chapterIdx: Int, locator: String, quote: String, note: String, color: String, uuid: String?) -> Unit = { _, _, _, _, _, _ -> },
    onDeleteAnnotation: (LocalAnnotationEntity) -> Unit = {},
    onCreateCardFromQuote: (cardType: String, front: String, back: String, annoUuid: String) -> Unit = { _, _, _, _ -> },
    onShareQuoteCard: (quote: String, note: String) -> Unit = { _, _ -> },
    onAddBookmark: (chapterIdx: Int, locator: String, label: String, snippet: String) -> Unit = { _, _, _, _ -> },
    onRemoveBookmark: (Long) -> Unit = {},
    onReadingHeartbeat: (deltaSeconds: Int, wordsRead: Int) -> Unit = { _, _ -> },
    onPomodoroComplete: (focusMinutes: Int) -> Unit = {},
    aiSession: AiCompanionSessionUi = AiCompanionSessionUi(),
    onAskAi: (chapterIdx: Int, sceneType: String, quote: String, question: String) -> Unit = { _, _, _, _ -> },
    onLoadFullChapter: suspend (Int) -> LocalBookChapterEntity? = { idx -> chapters.find { it.chapterIndex == idx } },
    onSearchFullBook: (suspend (String) -> List<InBookSearcher.SearchHit>)? = null
) {
    val context = LocalContext.current
    val isPdfMode = book?.format?.equals("PDF", ignoreCase = true) == true &&
        !book.localFilePath.isNullOrBlank() &&
        File(book.localFilePath).exists()

    // D1：旋转屏幕后阅读位置不能丢 —— 用 rememberSaveable 跟随 savedInstanceState
    var showChrome by rememberSaveable(bookId) { mutableStateOf(true) }
    var showStyleSheet by remember(bookId) { mutableStateOf(false) }
    var showAudioSheet by remember(bookId) { mutableStateOf(false) }
    var showTocDrawer by remember(bookId) { mutableStateOf(false) }
    var showSearchDialog by remember(bookId) { mutableStateOf(false) }
    var showAiDialog by remember(bookId) { mutableStateOf(false) }
    var showPomodoroDialog by remember(bookId) { mutableStateOf(false) }

    var currentLocator by rememberSaveable(bookId) { mutableStateOf(initialLocator) }
    var currentPct by rememberSaveable(bookId) { mutableStateOf(initialProgressPct) }
    var currentChapter by rememberSaveable(bookId) { mutableIntStateOf(parseInitialChapter(initialLocator)) }

    var readerTheme by remember(savedThemeName) { mutableStateOf(AndroidReaderTheme.fromName(savedThemeName)) }
    var fontSizeSp by remember(savedFontSizeSp) { mutableIntStateOf(savedFontSizeSp) }
    var lineHeight by remember(savedLineHeight) { mutableFloatStateOf(savedLineHeight) }
    var dyslexiaFriendly by remember(savedDyslexia) { mutableStateOf(savedDyslexia) }
    var warmFilterAlpha by remember(savedWarmFilter) { mutableFloatStateOf(savedWarmFilter) }

    // 学术脚注悬浮预览与划词批注弹窗状态
    var activeFootnoteText by remember(bookId) { mutableStateOf<String?>(null) }

    // ==================== D4：沉浸式阅读 ====================
    // 阅读时保持屏幕常亮；工具栏收起时隐藏状态栏与导航栏，退出阅读器恢复。
    val readerView = LocalView.current
    DisposableEffect(Unit) {
        readerView.keepScreenOn = true
        val window = readerView.context.findActivity()?.window
        onDispose {
            readerView.keepScreenOn = false
            if (window != null) {
                WindowCompat.getInsetsController(window, readerView)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    LaunchedEffect(showChrome) {
        val window = readerView.context.findActivity()?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, readerView)
        if (showChrome) {
            controller.show(WindowInsetsCompat.Type.systemBars())
        } else {
            // 从屏幕边缘下滑可临时唤出系统栏，不会把界面顶变形
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    }
    var selectedQuote by remember(bookId) { mutableStateOf<String?>(null) }

    // 45 分钟护眼提醒
    var eyeCarePromptVisible by remember(bookId) { mutableStateOf(false) }
    var eyeCareCycleKey by remember(bookId) { mutableIntStateOf(0) }
    var eyeCareDelayMin by remember(bookId) { mutableIntStateOf(45) }

    // 番茄钟领域引擎（支持 15 / 25 / 45 分钟专注）
    val pomodoroEngine = remember(bookId) { PomodoroTimerEngine(25) }
    var pomodoroSnapshot by remember(bookId) { mutableStateOf(pomodoroEngine.snapshot()) }

    // 本地合成白噪音引擎 + 后台锁屏 TTS 服务绑定（智能互斥）
    val ambienceEngine = remember { AmbienceAudioEngine() }
    var activeAmbience by remember { mutableStateOf(AmbiencePreset.NONE) }
    var ttsPlaying by remember(bookId) { mutableStateOf(false) }
    var ttsSpeed by remember { mutableFloatStateOf(1.0f) }
    var ttsSleepMin by remember { mutableIntStateOf(30) }
    var ttsServiceRef by remember { mutableStateOf<TtsReaderService?>(null) }

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var rendererReady by remember(bookId) { mutableStateOf(false) }
    // A3：渲染进程崩溃后靠它换一代新的 WebView
    var rendererGeneration by remember(bookId) { mutableIntStateOf(0) }
    // A3：以 https 方式提供本地渲染器，替代 file:// + allowFileAccess
    val assetLoader = remember(context) { ReaderAssetHost.create(context) }
    // WebView 渲染器超时或报错时降级为原生文本渲染，同时支持用户手动一键切换双引擎
    var webViewFailed by remember(bookId) { mutableStateOf(false) }
    var preferNativeEngine by remember { mutableStateOf(false) }
    var activeFullChapter by remember(bookId) { mutableStateOf<LocalBookChapterEntity?>(null) }
    var lastInteractionMillis by remember(bookId) { mutableLongStateOf(System.currentTimeMillis()) }

    // 按需单章加载正文（避免一次性将全书几百章 HTML 读入内存导致 SQLite CursorWindow 2MB 崩溃）
    LaunchedEffect(bookId, currentChapter, chapters.size) {
        if (chapters.isEmpty()) {
            activeFullChapter = null
        } else {
            val outline = chapters.firstOrNull { it.chapterIndex == currentChapter } ?: chapters.first()
            val full = onLoadFullChapter(outline.chapterIndex)
            activeFullChapter = if (full != null && (full.htmlContent.isNotBlank() || full.plainText.isNotBlank())) {
                full
            } else {
                outline
            }
        }
    }

    // 绑定与释放后台 TTS 服务及白噪音资源
    DisposableEffect(context) {
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                val binder = service as? TtsReaderService.LocalBinder
                val svc = binder?.getService()
                ttsServiceRef = svc
                // BUG-14：旋转屏幕会重建 Activity，但听书服务一直在跑。
                // 重新绑定时把「正在朗读」的状态读回来，界面就不会显示成已停止。
                if (svc != null) {
                    ttsPlaying = svc.isSpeaking()
                }
            }
            override fun onServiceDisconnected(name: ComponentName?) {
                ttsServiceRef = null
            }
        }
        val intent = Intent(context, TtsReaderService::class.java)
        try {
            context.bindService(intent, conn, Context.BIND_AUTO_CREATE)
        } catch (_: Exception) {
        }

        onDispose {
            ambienceEngine.stop()
            // BUG-14：只有真正退出阅读器（Activity 正在结束）时才停止朗读；
            // 旋转屏幕、分屏等重建场景要保留后台朗读，否则听书会被打断。
            val activity = context as? android.app.Activity
            if (activity == null || activity.isFinishing) {
                ttsServiceRef?.onChapterFinished = null
                ttsServiceRef?.onSpeechError = null
                ttsServiceRef?.stopSpeaking()
            }
            try {
                context.unbindService(conn)
            } catch (_: Exception) {
            }
        }
    }

    // 朗读请求计数器：只有用户点了「开始朗读」或自动续章时才 +1。
    // 旋转屏幕后 ttsPlaying 会被恢复成 true，但计数器归零，因此不会把当前章从头重读一遍。
    var ttsRequestTick by remember(bookId) { mutableIntStateOf(0) }

    // 当章节切换且正在朗读时，自动续读新章节完整正文
    LaunchedEffect(ttsRequestTick, activeFullChapter) {
        if (!ttsPlaying || ttsRequestTick == 0) return@LaunchedEffect
        val chapter = activeFullChapter
        // BUG-15：换章瞬间 activeFullChapter 还是上一章的内容，
        // 必须等它真正加载到当前章再朗读，否则会先读一段上一章。
        if (chapter != null && chapter.chapterIndex != currentChapter) return@LaunchedEffect
        val textToSpeak = chapter?.plainText?.takeIf { it.isNotBlank() }
            ?: chapters.find { it.chapterIndex == currentChapter }?.plainText
            ?: "正在朗读《$bookTitle》第 $currentChapter 章"
        ttsServiceRef?.setPlaybackRate(ttsSpeed)
        ttsServiceRef?.speakParagraph(textToSpeak, "ch-$bookId-$currentChapter")
    }

    // 渲染器就绪看门狗：8 秒内未回调 onPageFinished 才判定 WebView 不可用，降级原生渲染。
    // BUG-13：原来只等 3 秒，低端机首次初始化 WebView 内核经常超过 3 秒，
    // 于是一进来就判死、永久降级 —— 这很可能就是“看不到正常排版”的成因之一。
    LaunchedEffect(bookId, isPdfMode, rendererGeneration) {
        if (isPdfMode) return@LaunchedEffect
        webViewFailed = false
        delay(WEBVIEW_READY_TIMEOUT_MS)
        if (!rendererReady) {
            android.util.Log.w(
                "JoyReadReader",
                "渲染器 ${WEBVIEW_READY_TIMEOUT_MS}ms 内未就绪（rendererReady=false），临时降级为原生文本渲染"
            )
            // A3：把现场写进本地诊断日志，几条日志就能分清是内核版本问题、注入时机问题还是章节数据为空
            ReaderDiagnostics.record(
                "renderer_timeout",
                ReaderDiagnostics.environment() + mapOf(
                    "bookId" to bookId,
                    "chapters" to chapters.size,
                    "outlineLoaded" to (activeFullChapter != null),
                    "htmlLen" to (activeFullChapter?.htmlContent?.length ?: 0),
                    "plainLen" to (activeFullChapter?.plainText?.length ?: 0),
                    "generation" to rendererGeneration
                )
            )
            webViewFailed = true
        }
    }

    val highlightsJson = remember(annotations) {
        val arr = JSONArray()
        for (a in annotations) {
            if (!a.deleted && a.quoteText.isNotBlank()) {
                arr.put(
                    JSONObject().apply {
                        put("chapterIndex", a.chapterIndex)
                        put("quoteText", a.quoteText)
                        put("color", a.color)
                    }
                )
            }
        }
        arr.toString()
    }

    // 仅向 WebView 注入当前单章 HTML（轻量级 ~10KB，彻底根除整书多 MB JSON evaluateJavascript 截断与白屏）
    LaunchedEffect(rendererReady, activeFullChapter, chapters.size, preferNativeEngine) {
        val ch = activeFullChapter
        if (rendererReady && !isPdfMode && !preferNativeEngine && ch != null) {
            val totalCh = chapters.size.coerceAtLeast(1)
            val htmlToRender = ch.htmlContent.ifBlank {
                // BUG-24：纯文本章节拼 HTML 前必须转义，否则正文里的 <、>、& 会被当成标签解析，
                // 轻则排版错乱，重则被注入脚本（WebView 开着 JS）。
                "<h2>${escapeHtml(ch.title)}</h2>" + ch.plainText.split("\n")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .joinToString("") { "<p>${escapeHtml(it)}</p>" }
            }
            val qLoc = JSONObject.quote(ch.startLocator.ifBlank { currentLocator })
            val qHtml = JSONObject.quote(htmlToRender)
            webViewRef?.evaluateJavascript(
                "window.joyRead && window.joyRead.renderSingleChapter(${ch.chapterIndex}, $totalCh, $qLoc, $qHtml, false);",
                null
            )
        }
    }

    LaunchedEffect(rendererReady, highlightsJson, activeFullChapter) {
        if (rendererReady && !isPdfMode && !preferNativeEngine && activeFullChapter != null) {
            val quotedHl = JSONObject.quote(highlightsJson)
            webViewRef?.evaluateJavascript(
                "window.joyRead && window.joyRead.renderHighlights($quotedHl);",
                null
            )
        }
    }

    // BUG-23：计时相关协程必须跟随生命周期。
    // 原来用的是 LaunchedEffect + while(true)，应用退到后台后照样在计时：
    // 心跳会把「放在后台」的时间算成阅读时长，护眼提醒也在后台走完。
    val lifecycleOwner = LocalLifecycleOwner.current
    // 循环里要读最新的读速与回调，不能捕获启动那一刻的旧值
    val latestAvgCpm by rememberUpdatedState(avgReadingCpm)
    val latestHeartbeat by rememberUpdatedState(onReadingHeartbeat)

    // 45 分钟护眼轻提醒协程（仅在前台累计）
    LaunchedEffect(bookId, eyeCareCycleKey, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            delay(eyeCareDelayMin * 60_000L)
            eyeCarePromptVisible = true
        }
    }

    // 番茄钟专注倒计时协程
    LaunchedEffect(pomodoroSnapshot.phase) {
        while (pomodoroSnapshot.phase == PomodoroTimerEngine.Phase.FOCUS) {
            delay(1000L)
            val (completed, nextSnap) = pomodoroEngine.tick(1)
            pomodoroSnapshot = nextSnap
            if (completed) {
                onPomodoroComplete(nextSnap.focusMinutes)
                break
            }
        }
    }

    // BR-25: 真实有效阅读心跳采集（每 15 秒采样一次；若超过 180 秒无翻页/点击交互则暂停累计挂机时长）
    // BUG-23：改用 repeatOnLifecycle，退到后台就停止采样
    LaunchedEffect(bookId, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(15_000L)
                val idleMs = System.currentTimeMillis() - lastInteractionMillis
                if (idleMs <= 180_000L) {
                    val cpm = latestAvgCpm.coerceIn(100, 1200)
                    val estimatedWords = ((cpm * 15) / 60).coerceAtLeast(25)
                    latestHeartbeat(15, estimatedWords)
                }
            }
        }
    }

    // 自适应个人读速剩余时间估算
    val totalChapters = chapters.size.coerceAtLeast(1)
    val currentChapterEntity = chapters.find { it.chapterIndex == currentChapter }
    val safeCpm = avgReadingCpm.coerceAtLeast(120)
    val chapterRemainMin = ((currentChapterEntity?.wordCount ?: 600) / safeCpm).coerceAtLeast(1)
    val remainingWordsTotal = chapters
        .filter { it.chapterIndex >= currentChapter }
        .sumOf { it.wordCount }
        .coerceAtLeast(currentChapterEntity?.wordCount ?: 0)
    val bookRemainMin = (remainingWordsTotal / safeCpm).coerceAtLeast(1)

    val isDarkReader = readerTheme == AndroidReaderTheme.OLED
    val accentColor = if (isDarkReader) Color(0xFF2DD4BF) else JoyReadPalette.PinePrimary

    fun jumpToChapter(targetCh: Int) {
        lastInteractionMillis = System.currentTimeMillis()
        val clampedCh = targetCh.coerceIn(1, totalChapters)
        currentChapter = clampedCh
        val targetOutline = chapters.find { it.chapterIndex == clampedCh }
        val loc = when {
            isPdfMode -> "pdf:p=$clampedCh:y=0.00"
            targetOutline != null && targetOutline.startLocator.isNotBlank() -> targetOutline.startLocator
            currentLocator.startsWith("txt:") -> "txt:c=$clampedCh:o=0"
            else -> "epubcfi(/6/${clampedCh * 2 + 2}[ch${clampedCh.toString().padStart(2, '0')}]!/4/2/1:0)"
        }
        // BUG-04：进入某章表示读到了这一章的开头，
        // 进度应该是 (章序号-1)/总章数，而不是 章序号/总章数（那样两章的书一打开就是 50%）。
        val pct = (((clampedCh - 1).toDouble() / totalChapters.toDouble()) * 100.0).coerceIn(0.0, 100.0)
        currentLocator = loc
        currentPct = pct
        onProgressPersist(loc, pct, clampedCh)
        // 正在听书时换章，自动接着朗读新章
        if (ttsPlaying) ttsRequestTick += 1
    }

    // BUG-05：一段（一章）读完自动接下一章；到最后一章读完就停下并复位按钮
    LaunchedEffect(ttsServiceRef, totalChapters) {
        val svc = ttsServiceRef ?: return@LaunchedEffect
        svc.onChapterFinished = {
            if (currentChapter < totalChapters) {
                jumpToChapter(currentChapter + 1)
            } else {
                ttsPlaying = false
            }
        }
        svc.onSpeechError = {
            ttsPlaying = false
            android.widget.Toast
                .makeText(context, "语音朗读失败，请检查系统 TTS 语音包是否已安装", android.widget.Toast.LENGTH_LONG)
                .show()
        }
    }

    // D1：系统返回键逐层处理 —— 先关抽屉，再取消选中，最后才退出阅读器。
    // 之前完全没有拦截，按返回键会直接退出应用，阅读位置和正在看的批注一起丢。
    BackHandler {
        when {
            showStyleSheet -> showStyleSheet = false
            showAudioSheet -> showAudioSheet = false
            selectedQuote != null -> selectedQuote = null
            activeFootnoteText != null -> activeFootnoteText = null
            else -> onBack()
        }
    }

    // 原生兜底渲染：手动切引擎和自动降级共用同一份内容，避免两处参数写歪
    val nativeFallbackContent: @Composable (Boolean) -> Unit = { isManual ->
        NativeChapterTextFallback(
            chapter = activeFullChapter ?: currentChapterEntity,
            totalChapters = totalChapters,
            hasChapters = chapters.isNotEmpty(),
            theme = readerTheme,
            fontSizeSp = fontSizeSp,
            lineHeight = lineHeight,
            dyslexiaFriendly = dyslexiaFriendly,
            isManualNativeMode = isManual,
            onPrevPage = { jumpToChapter(currentChapter - 1) },
            onNextPage = { jumpToChapter(currentChapter + 1) },
            onToggleChrome = {
                lastInteractionMillis = System.currentTimeMillis()
                showChrome = !showChrome
                if (!showChrome) {
                    showStyleSheet = false
                    showAudioSheet = false
                }
            },
            onQuoteCurrentChapter = { excerpt ->
                lastInteractionMillis = System.currentTimeMillis()
                selectedQuote = excerpt
            },
            onSwitchToWebEngine = {
                preferNativeEngine = false
                rendererReady = false
                webViewFailed = false
            }
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(readerTheme.swatchColor)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                val native = keyEvent.nativeKeyEvent
                val isVolumeKey = native.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
                    native.keyCode == KeyEvent.KEYCODE_VOLUME_UP
                // BUG-12：听书或白噪音正在播放时不拦截音量键 —— 用户这时候按音量键
                // 十有八九是想调音量，结果书被翻了一章，声音却没变。
                // 设置里也可以整体关掉音量键翻页。
                val shouldHandle = isVolumeKey &&
                    volumeKeyTurn &&
                    !ttsPlaying &&
                    activeAmbience == AmbiencePreset.NONE
                if (!shouldHandle) {
                    false
                } else {
                    if (native.action == KeyEvent.ACTION_DOWN && native.repeatCount == 0) {
                        if (native.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
                            jumpToChapter(currentChapter + 1)
                        } else {
                            jumpToChapter(currentChapter - 1)
                        }
                    }
                    true
                }
            }
    ) {
        // ==================== 正文渲染核心：原生 PdfRenderer 或混合 EPUB/TXT WebView ====================
        if (isPdfMode && book?.localFilePath != null) {
            NativePdfPageRenderer(
                pdfPath = book.localFilePath,
                pageNumber = currentChapter,
                totalPages = totalChapters,
                isNightMode = isDarkReader,
                onPrevPage = { jumpToChapter(currentChapter - 1) },
                onNextPage = { jumpToChapter(currentChapter + 1) },
                onToggleChrome = {
                    lastInteractionMillis = System.currentTimeMillis()
                    showChrome = !showChrome
                }
            )
        } else if (preferNativeEngine) {
            // 用户主动切到原生引擎：此时可以释放 WebView 省内存
            nativeFallbackContent(true)
        } else {
            Box(modifier = Modifier.fillMaxSize()) {
            // A3：渲染进程崩溃后通过递增 generation 重建 WebView
            key(rendererGeneration) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        // A3：渲染器通过 WebViewAssetLoader 以 https 方式提供，
                        // 因此可以彻底关掉文件访问，缩小攻击面
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.setSupportZoom(false)
                        settings.builtInZoomControls = false
                        // D5：跟随系统「字体大小」设置缩放正文，无障碍字号放大后才看得清
                        runCatching {
                            val fontScale = ctx.resources.configuration.fontScale
                            settings.textZoom = (fontScale * 100).toInt().coerceIn(85, 200)
                        }
                        setBackgroundColor(android.graphics.Color.parseColor(readerTheme.bgHex))
                        webViewClient = object : WebViewClient() {
                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): WebResourceResponse? {
                                val url = request?.url ?: return null
                                return assetLoader.shouldInterceptRequest(url)
                            }

                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean = true

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?
                            ) {
                                super.onReceivedError(view, request, error)
                                if (request?.isForMainFrame == true) {
                                    android.util.Log.e(
                                        "JoyReadReader",
                                        "渲染器加载失败: ${error?.description} (code=${error?.errorCode})"
                                    )
                                    // A3：记录现场，便于定位白屏根因
                                    ReaderDiagnostics.record(
                                        "main_frame_error",
                                        ReaderDiagnostics.environment() + mapOf(
                                            "url" to request.url,
                                            "desc" to error?.description,
                                            "code" to error?.errorCode,
                                            "chapters" to chapters.size,
                                            "htmlLen" to (activeFullChapter?.htmlContent?.length ?: 0)
                                        )
                                    )
                                    webViewFailed = true
                                }
                            }

                            override fun onReceivedHttpError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                errorResponse: android.webkit.WebResourceResponse?
                            ) {
                                super.onReceivedHttpError(view, request, errorResponse)
                                // A3：AssetLoader 路径写错时表现为 404，这里能直接看到
                                ReaderDiagnostics.record(
                                    "http_error",
                                    mapOf(
                                        "url" to request?.url,
                                        "status" to errorResponse?.statusCode,
                                        "mainFrame" to request?.isForMainFrame
                                    )
                                )
                                if (request?.isForMainFrame == true) {
                                    webViewFailed = true
                                }
                            }

                            /**
                             * A3：渲染进程崩溃（内存不足、内核 bug）时如果不处理，整个应用会被系统杀掉。
                             * 返回 true 表示"已处理"，然后重建一个干净的 WebView 继续用。
                             */
                            override fun onRenderProcessGone(
                                view: WebView?,
                                detail: android.webkit.RenderProcessGoneDetail?
                            ): Boolean {
                                ReaderDiagnostics.record(
                                    "render_process_gone",
                                    ReaderDiagnostics.environment() + mapOf(
                                        "crashed" to detail?.didCrash(),
                                        "priority" to detail?.rendererPriorityAtExit(),
                                        "chapters" to chapters.size
                                    )
                                )
                                try {
                                    view?.let {
                                        (it.parent as? ViewGroup)?.removeView(it)
                                        it.destroy()
                                    }
                                } catch (_: Exception) {
                                }
                                webViewRef = null
                                rendererReady = false
                                webViewFailed = true
                                // 换一代 WebView 重建
                                rendererGeneration += 1
                                return true
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                rendererReady = true
                                webViewFailed = false
                                view?.evaluateJavascript(
                                    "window.joyRead && window.joyRead.applyTheme('${readerTheme.bgHex}', '${readerTheme.fgHex}', $fontSizeSp, $lineHeight, $dyslexiaFriendly);",
                                    null
                                )
                            }
                        }
                        webChromeClient = object : android.webkit.WebChromeClient() {
                            override fun onConsoleMessage(msg: android.webkit.ConsoleMessage?): Boolean {
                                android.util.Log.d(
                                    "JoyReadReader",
                                    "[${msg?.messageLevel()}] ${msg?.message()} @${msg?.lineNumber()}"
                                )
                                // A3：只记警告与错误，正常日志不落盘，避免日志被刷满
                                val level = msg?.messageLevel()
                                if (level == android.webkit.ConsoleMessage.MessageLevel.ERROR ||
                                    level == android.webkit.ConsoleMessage.MessageLevel.WARNING
                                ) {
                                    ReaderDiagnostics.record(
                                        "console_$level",
                                        mapOf(
                                            "msg" to msg?.message(),
                                            "line" to msg?.lineNumber(),
                                            "source" to msg?.sourceId()
                                        )
                                    )
                                }
                                return true
                            }
                        }
                        addJavascriptInterface(
                            JoyReadBridge(
                                onProgressChanged = { loc, pct, ch ->
                                    lastInteractionMillis = System.currentTimeMillis()
                                    currentLocator = loc
                                    currentPct = pct
                                    currentChapter = ch
                                    onProgressPersist(loc, pct, ch)
                                },
                                onQuoteSelected = { quote, _ ->
                                    lastInteractionMillis = System.currentTimeMillis()
                                    selectedQuote = quote
                                },
                                onToggleChrome = {
                                    lastInteractionMillis = System.currentTimeMillis()
                                    showChrome = !showChrome
                                    if (!showChrome) {
                                        showStyleSheet = false
                                        showAudioSheet = false
                                    }
                                },
                                onFootnoteTap = { noteText ->
                                    lastInteractionMillis = System.currentTimeMillis()
                                    activeFootnoteText = noteText
                                }
                            ),
                            "JoyReadBridge"
                        )
                        // 延后到视图附着后再加载：部分机型在 attach 前 loadUrl 会静默失败，
                        // 导致 onPageFinished 永不回调、正文区空白。
                        // A3：改走 WebViewAssetLoader 的 https 源，配合 allowFileAccess=false
                        post { loadUrl(ReaderAssetHost.ENTRY_URL) }
                        webViewRef = this
                    }
                },
                update = { webView ->
                    if (rendererReady) {
                        webView.evaluateJavascript(
                            "window.joyRead && window.joyRead.applyTheme('${readerTheme.bgHex}', '${readerTheme.fgHex}', $fontSizeSp, $lineHeight, $dyslexiaFriendly);",
                            null
                        )
                    }
                },
                onRelease = { webView ->
                    webView.stopLoading()
                    webView.removeJavascriptInterface("JoyReadBridge")
                    webView.destroy()
                    if (webViewRef === webView) webViewRef = null
                }
            )
            }

            // BUG-13：降级时把原生渲染盖在 WebView 上面，而不是把 WebView 移出界面。
            // 移出组合会让 WebView 被销毁、onPageFinished 永远不再回调，降级就变成了永久的；
            // 现在 WebView 留在原位继续加载，加载好后 onPageFinished 把 webViewFailed 置回 false，
            // 这一层自动消失，用户就回到了正常排版。
            if (webViewFailed || (rendererReady && chapters.isEmpty())) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(readerTheme.swatchColor)
                ) {
                    nativeFallbackContent(false)
                }
            }
            }
        }

        // ==================== 顶部自适应工具栏 + 72h 跨天前情回顾卡片 ====================
        AnimatedVisibility(
            visible = showChrome,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = readerTheme.chromeBg.copy(alpha = 0.96f),
                    shadowElevation = 3.dp
                ) {
                    Column(modifier = Modifier.statusBarsPadding()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = onBack) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_arrow_back),
                                    contentDescription = "返回书架",
                                    tint = readerTheme.chromeFg,
                                    modifier = Modifier.size(22.dp)
                                )
                            }

                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = bookTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = readerTheme.chromeFg,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${currentChapterEntity?.title ?: "第 $currentChapter 章"} · 本章约剩 ${chapterRemainMin}m / 全书 ${bookRemainMin}m",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = readerTheme.chromeFg.copy(alpha = 0.68f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (!isPdfMode) {
                                    IconButton(onClick = { showSearchDialog = true }) {
                                        Icon(
                                            painter = painterResource(id = R.drawable.ic_search),
                                            contentDescription = "书内全文检索",
                                            tint = readerTheme.chromeFg,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        val title = currentChapterEntity?.title ?: "第 $currentChapter 章"
                                        val snippet = currentChapterEntity?.plainText?.take(48).orEmpty()
                                        onAddBookmark(currentChapter, currentLocator, title, snippet)
                                    }
                                ) {
                                    Icon(
                                        painter = painterResource(id = R.drawable.ic_bookmark),
                                        contentDescription = "添加书签",
                                        tint = if (bookmarks.any { it.chapterIndex == currentChapter }) {
                                            JoyReadPalette.AmberGold
                                        } else {
                                            readerTheme.chromeFg
                                        },
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Text(
                                    text = "回顾",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accentColor,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .padding(end = 6.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { onOpen72hRecap() }
                                        .padding(horizontal = 6.dp, vertical = 4.dp)
                                )
                            }
                        }

                        LinearProgressIndicator(
                            progress = { (currentPct / 100.0).toFloat().coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.5.dp),
                            color = accentColor,
                            trackColor = readerTheme.chromeFg.copy(alpha = 0.1f)
                        )
                    }
                }

                // 创新点二：72 小时跨天续读「前情回顾卡片」
                if (show72hRecap) {
                    val prevChapters = chapters
                        .filter { it.chapterIndex <= currentChapter }
                        .takeLast(2)
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = readerTheme.chromeBg),
                        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f)),
                        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "✦ 前情脉络速览（按 ${safeCpm} 字/分估算全书约剩 ${bookRemainMin} 分钟）",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = accentColor,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "收起",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = readerTheme.chromeFg.copy(alpha = 0.65f),
                                    modifier = Modifier.clickable { onDismiss72hRecap() }
                                )
                            }
                            if (prevChapters.isEmpty()) {
                                Text(
                                    text = "您正处于本书起始篇章，随时长按正文可添加高亮批注或向 AI 伴读提问。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = readerTheme.chromeFg
                                )
                            } else {
                                prevChapters.forEach { ch ->
                                    Text(
                                        text = "• ${ch.title}：${ch.summaryText.ifBlank { ch.plainText.take(72) }}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = readerTheme.chromeFg
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // ==================== 学术脚注悬浮预览卡片（创新点六） ====================
        activeFootnoteText?.let { note ->
            Card(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 24.dp)
                    .fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF102231)),
                elevation = CardDefaults.cardElevation(defaultElevation = 10.dp)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "原文注释预览",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color(0xFF5EEAD4),
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "关闭",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFFBBF24),
                            modifier = Modifier.clickable { activeFootnoteText = null }
                        )
                    }
                    Text(
                        text = note,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White
                    )
                }
            }
        }

        // ==================== 底部抽屉（排版护眼 / 听书与白噪音互斥台 / 五联主控坞） ====================
        AnimatedVisibility(
            visible = showChrome,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // D8：全书进度滑杆。长书翻目录找章节很累，直接拖到百分比更快。
                if (!isPdfMode && totalChapters > 1) {
                    var dragChapter by remember(currentChapter, totalChapters) {
                        mutableFloatStateOf(currentChapter.toFloat())
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "第 ${dragChapter.toInt().coerceIn(1, totalChapters)} / $totalChapters 章",
                            style = MaterialTheme.typography.labelSmall,
                            color = readerTheme.chromeFg
                        )
                        Slider(
                            value = dragChapter,
                            onValueChange = { dragChapter = it },
                            onValueChangeFinished = {
                                val target = dragChapter.toInt().coerceIn(1, totalChapters)
                                if (target != currentChapter) jumpToChapter(target)
                            },
                            valueRange = 1f..totalChapters.toFloat(),
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 10.dp)
                        )
                    }
                }

                if (showStyleSheet) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = readerTheme.chromeBg),
                        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
                        border = BorderStroke(1.dp, readerTheme.chromeFg.copy(alpha = 0.12f))
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                AndroidReaderTheme.entries.forEach { themeItem ->
                                    val selected = readerTheme == themeItem
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable {
                                                readerTheme = themeItem
                                                onSavePreference(themeItem.name, null, null, null, null)
                                            }
                                            .padding(horizontal = 6.dp, vertical = 4.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(32.dp)
                                                .clip(CircleShape)
                                                .background(themeItem.swatchColor)
                                                .border(
                                                    width = if (selected) 2.5.dp else 1.dp,
                                                    color = if (selected) accentColor else Color.Gray.copy(alpha = 0.4f),
                                                    shape = CircleShape
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (selected) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(9.dp)
                                                        .clip(CircleShape)
                                                        .background(accentColor)
                                                )
                                            }
                                        }
                                        Text(
                                            text = themeItem.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (selected) accentColor else readerTheme.chromeFg.copy(alpha = 0.8f)
                                        )
                                    }
                                }
                            }

                            HorizontalDivider(color = readerTheme.chromeFg.copy(alpha = 0.08f))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            fontSizeSp = (fontSizeSp - 1).coerceAtLeast(13)
                                            onSavePreference(null, fontSizeSp, null, null, null)
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 11.dp, vertical = 5.dp)
                                    ) {
                                        Text("A-", color = readerTheme.chromeFg)
                                    }
                                    Text(
                                        text = "${fontSizeSp}sp",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = readerTheme.chromeFg
                                    )
                                    OutlinedButton(
                                        onClick = {
                                            fontSizeSp = (fontSizeSp + 1).coerceAtMost(28)
                                            onSavePreference(null, fontSizeSp, null, null, null)
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 11.dp, vertical = 5.dp)
                                    ) {
                                        Text("A+", color = readerTheme.chromeFg)
                                    }
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    ReaderToggleChip(
                                        label = if (dyslexiaFriendly) "宽字距·开" else "宽字距",
                                        active = dyslexiaFriendly,
                                        accentColor = accentColor,
                                        baseFg = readerTheme.chromeFg,
                                        onClick = {
                                            dyslexiaFriendly = !dyslexiaFriendly
                                            onSavePreference(null, null, null, dyslexiaFriendly, null)
                                        }
                                    )
                                    ReaderToggleChip(
                                        label = if (warmFilterAlpha > 0f) {
                                            "柔光 ${(warmFilterAlpha * 100).toInt()}%"
                                        } else {
                                            "琥珀柔光"
                                        },
                                        active = warmFilterAlpha > 0f,
                                        accentColor = JoyReadPalette.AmberGold,
                                        baseFg = readerTheme.chromeFg,
                                        onClick = {
                                            warmFilterAlpha = when {
                                                warmFilterAlpha < 0.05f -> 0.12f
                                                warmFilterAlpha < 0.18f -> 0.22f
                                                else -> 0f
                                            }
                                            onSavePreference(null, null, null, null, warmFilterAlpha)
                                        }
                                    )
                                    ReaderToggleChip(
                                        label = if (preferNativeEngine) "原生排版·开" else "原生排版",
                                        active = preferNativeEngine,
                                        accentColor = accentColor,
                                        baseFg = readerTheme.chromeFg,
                                        onClick = { preferNativeEngine = !preferNativeEngine }
                                    )
                                    // BUG-12：音量键翻页开关。听书/白噪音播放时无论开关如何都让位给系统音量。
                                    ReaderToggleChip(
                                        label = if (volumeKeyTurn) "音量键翻页·开" else "音量键翻页",
                                        active = volumeKeyTurn,
                                        accentColor = accentColor,
                                        baseFg = readerTheme.chromeFg,
                                        onClick = { onToggleVolumeKeyTurn(!volumeKeyTurn) }
                                    )
                                }
                            }
                        }
                    }
                }

                // 2. 锁屏 TTS 语音听书 + 4 组本地专注白噪音智能互斥控制台
                if (showAudioSheet) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = readerTheme.chromeBg),
                        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
                        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.28f))
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            // TTS 锁屏朗读行
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        painter = painterResource(id = R.drawable.ic_headphones),
                                        contentDescription = "TTS",
                                        tint = accentColor,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = if (ttsPlaying) "后台朗读中" else "语音听书 (TTS)",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = readerTheme.chromeFg
                                    )
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    ReaderToggleChip(
                                        label = "${ttsSpeed}x",
                                        active = ttsSpeed != 1.0f,
                                        accentColor = accentColor,
                                        baseFg = readerTheme.chromeFg,
                                        onClick = {
                                            ttsSpeed = when (ttsSpeed) {
                                                0.75f -> 1.0f
                                                1.0f -> 1.25f
                                                1.25f -> 1.5f
                                                1.5f -> 2.0f
                                                else -> 0.75f
                                            }
                                            ttsServiceRef?.setPlaybackRate(ttsSpeed)
                                        }
                                    )
                                    ReaderToggleChip(
                                        label = "${ttsSleepMin}m",
                                        active = ttsPlaying,
                                        accentColor = accentColor,
                                        baseFg = readerTheme.chromeFg,
                                        onClick = {
                                            ttsSleepMin = when (ttsSleepMin) {
                                                15 -> 30
                                                30 -> 60
                                                else -> 15
                                            }
                                            ttsServiceRef?.setSleepTimerMinutes(ttsSleepMin)
                                        }
                                    )
                                    ReaderToggleChip(
                                        label = if (ttsPlaying) "停止朗读" else "开始朗读",
                                        active = ttsPlaying,
                                        accentColor = if (ttsPlaying) JoyReadPalette.RoseAlert else accentColor,
                                        baseFg = readerTheme.chromeFg,
                                        onClick = {
                                            if (ttsPlaying) {
                                                ttsPlaying = false
                                                ttsServiceRef?.stopSpeaking()
                                            } else {
                                                // 智能互斥：开启 TTS 自动停止白噪音
                                                if (activeAmbience != AmbiencePreset.NONE) {
                                                    activeAmbience = AmbiencePreset.NONE
                                                    ambienceEngine.stop()
                                                }
                                                try {
                                                    context.startService(Intent(context, TtsReaderService::class.java))
                                                } catch (_: Exception) {
                                                }
                                                ttsPlaying = true
                                                ttsServiceRef?.setPlaybackRate(ttsSpeed)
                                                ttsServiceRef?.setSleepTimerMinutes(ttsSleepMin)
                                                // BUG-05：必须朗读「完整章节正文」。
                                                // currentChapterEntity 只是目录投影（plainText 被截到 600 字），
                                                // 用它朗读会导致长章节只读个开头；真正的全文在 activeFullChapter 里。
                                                val txt = activeFullChapter?.plainText?.takeIf { it.isNotBlank() }
                                                    ?: currentChapterEntity?.plainText
                                                    ?: "正在朗读《$bookTitle》第 $currentChapter 章"
                                                ttsServiceRef?.speakParagraph(txt, "ch-$bookId-$currentChapter")
                                            }
                                        }
                                    )
                                }
                            }

                            HorizontalDivider(color = readerTheme.chromeFg.copy(alpha = 0.08f))

                            // 4 组本地专注白噪音（与 TTS 自动互斥）
                            Text(
                                text = "本地专注白噪音（开启时与语音听书自动智能互斥）",
                                style = MaterialTheme.typography.labelSmall,
                                color = readerTheme.chromeFg.copy(alpha = 0.7f)
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(AmbiencePreset.entries) { preset ->
                                    ReaderToggleChip(
                                        label = preset.label,
                                        active = activeAmbience == preset && preset != AmbiencePreset.NONE,
                                        accentColor = accentColor,
                                        baseFg = readerTheme.chromeFg,
                                        onClick = {
                                            if (preset == AmbiencePreset.NONE || activeAmbience == preset) {
                                                activeAmbience = AmbiencePreset.NONE
                                                ambienceEngine.stop()
                                            } else {
                                                // 智能互斥：开启白噪音自动停止 TTS
                                                if (ttsPlaying) {
                                                    ttsPlaying = false
                                                    ttsServiceRef?.stopSpeaking()
                                                }
                                                activeAmbience = preset
                                                ambienceEngine.play(preset)
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                // 3. 底部五联操控坞：目录/笔记 | 排版护眼 | 番茄专注 | 听书/白噪 | AI 伴读
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = readerTheme.chromeBg.copy(alpha = 0.97f),
                    shadowElevation = 6.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ReaderDockItem(
                            iconRes = R.drawable.ic_toc_list,
                            label = "目录/笔记",
                            active = showTocDrawer,
                            accentColor = accentColor,
                            fgColor = readerTheme.chromeFg,
                            onClick = { showTocDrawer = true }
                        )

                        ReaderDockItem(
                            iconRes = R.drawable.ic_palette,
                            label = "排版护眼",
                            active = showStyleSheet,
                            accentColor = accentColor,
                            fgColor = readerTheme.chromeFg,
                            onClick = {
                                showStyleSheet = !showStyleSheet
                                if (showStyleSheet) showAudioSheet = false
                            }
                        )

                        val isFocusActive = pomodoroSnapshot.phase == PomodoroTimerEngine.Phase.FOCUS
                        ReaderDockItem(
                            iconRes = R.drawable.ic_timer,
                            label = if (isFocusActive) pomodoroSnapshot.formattedTime else "番茄专注",
                            active = isFocusActive,
                            accentColor = JoyReadPalette.AmberGold,
                            fgColor = readerTheme.chromeFg,
                            onClick = { showPomodoroDialog = true }
                        )

                        ReaderDockItem(
                            iconRes = if (activeAmbience != AmbiencePreset.NONE) {
                                R.drawable.ic_music_note
                            } else {
                                R.drawable.ic_headphones
                            },
                            label = when {
                                ttsPlaying -> "朗读中"
                                activeAmbience != AmbiencePreset.NONE -> activeAmbience.label
                                else -> "听书/白噪"
                            },
                            active = showAudioSheet || ttsPlaying || activeAmbience != AmbiencePreset.NONE,
                            accentColor = accentColor,
                            fgColor = readerTheme.chromeFg,
                            onClick = {
                                showAudioSheet = !showAudioSheet
                                if (showAudioSheet) showStyleSheet = false
                            }
                        )

                        Button(
                            onClick = {
                                showAiDialog = true
                                if (aiSession.answer.isBlank() && !aiSession.loading) {
                                    onAskAi(currentChapter, "SUMMARY", selectedQuote.orEmpty(), "")
                                }
                            },
                            shape = RoundedCornerShape(999.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = accentColor,
                                contentColor = if (isDarkReader) Color(0xFF042F2E) else Color.White
                            )
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_sparkles),
                                contentDescription = "AI 伴读",
                                modifier = Modifier.size(15.dp)
                            )
                            Text(" AI伴读", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }

        // ==================== 划词高亮、#标签/[[双链]]批注、转闪卡与金句图工作台 ====================
        selectedQuote?.let { quote ->
            QuoteAnnotationActionDialog(
                quote = quote,
                onSaveHighlightNote = { note, color ->
                    onSaveAnnotation(currentChapter, currentLocator, quote, note, color, null)
                    selectedQuote = null
                },
                onMakeQaCard = { note ->
                    val front = "《$bookTitle》第 $currentChapter 章提到的“${quote.take(36)}…”核心含义是什么？"
                    val back = if (note.isNotBlank()) "$note\n（原文：$quote）" else quote
                    onCreateCardFromQuote("QA", front, back, "quote-${System.currentTimeMillis()}")
                    selectedQuote = null
                },
                onMakeClozeCard = {
                    val keyTerm = quote.trim().take(10)
                    val clozeFront = quote.replaceFirst(keyTerm, "{{$keyTerm}}")
                    onCreateCardFromQuote("CLOZE", clozeFront, keyTerm, "cloze-${System.currentTimeMillis()}")
                    selectedQuote = null
                },
                onAskAiExplain = {
                    showAiDialog = true
                    onAskAi(currentChapter, "EXPLAIN", quote, "请结合本章上下文精解这段话")
                    selectedQuote = null
                },
                onOpenQuoteImage = { note ->
                    onShareQuoteCard(quote, note)
                    selectedQuote = null
                },
                onDismiss = { selectedQuote = null }
            )
        }

        // ==================== 目录 / 书签 / 本书笔记 三合一抽屉弹窗 ====================
        if (showTocDrawer) {
            TocBookmarksNotesDialog(
                chapters = chapters,
                currentChapter = currentChapter,
                bookmarks = bookmarks,
                annotations = annotations,
                onSelectChapter = { idx ->
                    showTocDrawer = false
                    jumpToChapter(idx)
                },
                onAddCurrentBookmark = {
                    val title = currentChapterEntity?.title ?: "第 $currentChapter 章"
                    onAddBookmark(currentChapter, currentLocator, title, currentChapterEntity?.plainText?.take(50).orEmpty())
                },
                onSelectBookmark = { bm ->
                    showTocDrawer = false
                    jumpToChapter(bm.chapterIndex)
                },
                onDeleteBookmark = onRemoveBookmark,
                onConvertNoteToCard = { anno ->
                    val front = anno.noteContent.ifBlank { "回顾《$bookTitle》第 ${anno.chapterIndex} 章重点摘录：" }
                    val back = anno.quoteText.ifBlank { anno.noteContent }
                    onCreateCardFromQuote("QA", front, back, anno.annotationUuid)
                },
                onShareNoteCard = { anno ->
                    showTocDrawer = false
                    onShareQuoteCard(anno.quoteText, anno.noteContent)
                },
                onDeleteNote = onDeleteAnnotation,
                onAddManualNote = {
                    showTocDrawer = false
                    selectedQuote = currentChapterEntity?.plainText?.take(68) ?: bookTitle
                },
                onDismiss = { showTocDrawer = false }
            )
        }

        // ==================== 书内全文检索弹窗（调用 InBookSearcher） ====================
        if (showSearchDialog) {
            InBookSearchModal(
                chapters = chapters,
                onSearchFullBook = onSearchFullBook,
                onJumpToChapter = { idx ->
                    showSearchDialog = false
                    jumpToChapter(idx)
                },
                onDismiss = { showSearchDialog = false }
            )
        }

        // ==================== 番茄专注计时控制台弹窗 ====================
        if (showPomodoroDialog) {
            PomodoroControlModal(
                snapshot = pomodoroSnapshot,
                onSelectMinutes = { mins -> pomodoroSnapshot = pomodoroEngine.reset(mins) },
                onStart = { pomodoroSnapshot = pomodoroEngine.start() },
                onPause = { pomodoroSnapshot = pomodoroEngine.pause() },
                onReset = { pomodoroSnapshot = pomodoroEngine.reset() },
                onDismiss = { showPomodoroDialog = false }
            )
        }

        // ==================== 章节语境 RAG 流式 AI 伴读抽屉 ====================
        if (showAiDialog) {
            AiCompanionModal(
                bookTitle = bookTitle,
                chapterIndex = currentChapter,
                session = aiSession,
                onTriggerScene = { scene, question ->
                    onAskAi(currentChapter, scene, selectedQuote.orEmpty(), question)
                },
                onSaveAsFlashcard = {
                    if (aiSession.answer.isNotBlank()) {
                        onCreateCardFromQuote(
                            "QA",
                            aiSession.question.ifBlank { "《$bookTitle》第 $currentChapter 章核心要点" },
                            aiSession.answer,
                            "ai-${System.currentTimeMillis()}"
                        )
                    }
                },
                onDismiss = { showAiDialog = false }
            )
        }

        // ==================== 45 分钟温情护眼提醒模态卡片 ====================
        if (eyeCarePromptVisible) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center
            ) {
                Card(
                    modifier = Modifier
                        .padding(28.dp)
                        .fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("温情护眼轻提醒", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = "您已连续专注阅读 $eyeCareDelayMin 分钟，建议远眺 6 米外放松双眼 2 分钟。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    eyeCarePromptVisible = false
                                    eyeCareDelayMin = 15
                                    eyeCareCycleKey += 1
                                },
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Text("15 分钟后再提醒")
                            }
                            Button(
                                onClick = {
                                    eyeCarePromptVisible = false
                                    eyeCareDelayMin = 45
                                    eyeCareCycleKey += 1
                                },
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Text("已休息，继续读")
                            }
                        }
                    }
                }
            }
        }

        // 夜间琥珀柔光抗蓝光护眼浮层（不绑定 clickable，绝不拦截底层触摸事件）
        if (warmFilterAlpha > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFFFFB74D).copy(alpha = warmFilterAlpha))
            )
        }
    }
}

/**
 * WebView 渲染器不可用时的原生兜底阅读视图。
 * 直接以 Compose 文本渲染当前章节的纯文本，确保任何设备上都能读到正文，
 * 不依赖 WebView、JS 注入或 assets 加载。
 */
@Composable
private fun NativeChapterTextFallback(
    chapter: LocalBookChapterEntity?,
    totalChapters: Int,
    hasChapters: Boolean,
    theme: AndroidReaderTheme,
    fontSizeSp: Int,
    lineHeight: Float,
    dyslexiaFriendly: Boolean,
    isManualNativeMode: Boolean,
    onPrevPage: () -> Unit,
    onNextPage: () -> Unit,
    onToggleChrome: () -> Unit,
    onQuoteCurrentChapter: (String) -> Unit,
    onSwitchToWebEngine: () -> Unit
) {
    val scrollState = rememberScrollState(chapter?.chapterIndex ?: 0)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.swatchColor)
            .clickable { onToggleChrome() }
    ) {
        if (chapter == null) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (hasChapters) "正在加载章节内容…" else "本书尚未解析出可显示的章节",
                    color = theme.chromeFg,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                if (!hasChapters) {
                    Text(
                        text = "请返回书架重新导入，或确认文件为标准 EPUB / PDF / TXT 格式",
                        color = theme.chromeFg.copy(alpha = 0.72f),
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                        textAlign = TextAlign.Center
                    )
                }
                OutlinedButton(onClick = onSwitchToWebEngine, shape = RoundedCornerShape(999.dp)) {
                    Text("切换 Web 精排重试")
                }
            }
        } else {
            val paragraphs = remember(chapter.plainText) {
                chapter.plainText
                    .split(Regex("\n+"))
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
            }

            SelectionContainer {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                        .padding(start = 24.dp, end = 24.dp, top = 86.dp, bottom = 118.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = chapter.title,
                        color = theme.chromeFg,
                        fontSize = (fontSizeSp * 1.24f).sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = (fontSizeSp * 1.45f).sp
                    )

                    HorizontalDivider(color = theme.chromeFg.copy(alpha = 0.14f))

                    if (paragraphs.isEmpty()) {
                        Text(
                            text = "本章暂无可显示的正文内容。",
                            color = theme.chromeFg,
                            fontSize = fontSizeSp.sp,
                            lineHeight = (fontSizeSp * lineHeight).sp
                        )
                    } else {
                        paragraphs.forEach { para ->
                            Text(
                                text = "\u3000\u3000$para",
                                color = theme.chromeFg,
                                fontSize = fontSizeSp.sp,
                                lineHeight = (fontSizeSp * lineHeight).sp,
                                letterSpacing = if (dyslexiaFriendly) 1.5.sp else 0.2.sp
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // 章节末尾内联翻章与摘录控制栏（绝不与底部常驻工具坞重叠遮挡）
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = onPrevPage,
                            enabled = chapter.chapterIndex > 1,
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Text("← 上一章", color = theme.chromeFg)
                        }

                        TextButton(
                            onClick = {
                                onQuoteCurrentChapter(chapter.plainText.take(90).ifBlank { chapter.title })
                            }
                        ) {
                            Text("摘录/制卡")
                        }

                        if (!isManualNativeMode) {
                            TextButton(onClick = onSwitchToWebEngine) {
                                Text("Web精排")
                            }
                        }

                        OutlinedButton(
                            onClick = onNextPage,
                            enabled = chapter.chapterIndex < totalChapters,
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Text("下一章 →", color = theme.chromeFg)
                        }
                    }
                }
            }
        }
    }
}

/** BUG-24：转义实现放在 HtmlEscape 里，便于单元测试。 */
private fun escapeHtml(raw: String): String = com.joyread.android.domain.parser.HtmlEscape.text(raw)

/**
 * BUG-17：PDF 渲染会话。
 * 打开一次文件、复用同一个 PdfRenderer，翻页时不再反复 open/close；
 * PdfRenderer 不是线程安全的，所有调用都在同一把锁里串行执行。
 */
private class PdfSession(private val path: String) {
    private var pfd: ParcelFileDescriptor? = null
    private var renderer: PdfRenderer? = null
    private var pageCount: Int = 0

    private fun ensureOpen(): Boolean {
        if (renderer != null) return true
        return try {
            val descriptor = ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY)
            pfd = descriptor
            val pdf = PdfRenderer(descriptor)
            renderer = pdf
            pageCount = pdf.pageCount
            pageCount > 0
        } catch (_: Exception) {
            close()
            false
        }
    }

    /**
     * 渲染第 [pageNumber] 页（从 1 开始）。
     * 位图按页面原始宽高比缩放到 [maxWidth]×[maxHeight] 的框内，不再分别封顶。
     */
    @Synchronized
    fun render(pageNumber: Int, maxWidth: Int, maxHeight: Int): Bitmap? {
        if (!ensureOpen()) return null
        val pdf = renderer ?: return null
        return try {
            val idx = (pageNumber - 1).coerceIn(0, (pageCount - 1).coerceAtLeast(0))
            val page = pdf.openPage(idx)
            try {
                val pageWidth = page.width.coerceAtLeast(1)
                val pageHeight = page.height.coerceAtLeast(1)
                val scale = minOf(
                    maxWidth.toFloat() / pageWidth,
                    maxHeight.toFloat() / pageHeight
                ).coerceAtLeast(0.2f)
                val width = (pageWidth * scale).toInt().coerceIn(1, maxWidth)
                val height = (pageHeight * scale).toInt().coerceIn(1, maxHeight)
                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(android.graphics.Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bitmap
            } finally {
                page.close()
            }
        } catch (_: Exception) {
            null
        }
    }

    @Synchronized
    fun close() {
        try {
            renderer?.close()
        } catch (_: Exception) {
        }
        try {
            pfd?.close()
        } catch (_: Exception) {
        }
        renderer = null
        pfd = null
        pageCount = 0
    }
}

/**
 * 原生 PdfRenderer 高清位图分页渲染器（零第三方重型依赖，支持夜间反色适配与翻页控制）
 */
@Composable
private fun NativePdfPageRenderer(
    pdfPath: String,
    pageNumber: Int,
    totalPages: Int,
    isNightMode: Boolean,
    onPrevPage: () -> Unit,
    onNextPage: () -> Unit,
    onToggleChrome: () -> Unit
) {
    val context = LocalContext.current
    val metrics = context.resources.displayMetrics
    // BUG-17：按屏幕像素渲染，并保证等比缩放（原来宽高各自封顶 1600/2400，
    // 大尺寸页面会被拉扁或压窄）。
    val maxWidthPx = metrics.widthPixels.coerceIn(720, 2160)
    val maxHeightPx = metrics.heightPixels.coerceIn(1024, 3240)

    // BUG-17：PdfRenderer 在阅读期间保持打开，翻页不再反复 open/close 文件
    val session = remember(pdfPath) { PdfSession(pdfPath) }
    DisposableEffect(pdfPath) {
        onDispose { session.close() }
    }

    // 页面位图缓存（最多 4 页）。位图不主动 recycle，交给 GC，
    // 避免把还在显示的位图回收掉导致崩溃。
    val cache = remember(pdfPath) {
        object : LinkedHashMap<Int, Bitmap>(4, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Bitmap>?): Boolean = size > MAX_CACHED_PDF_PAGES
        }
    }

    // 注意：这里不把 pageNumber 作为 key，翻页时先保留上一页画面，
    // 新位图渲染好再替换，避免中间出现一块白屏。
    var pageBitmap by remember(pdfPath) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(pdfPath, pageNumber) {
        cache[pageNumber]?.let {
            pageBitmap = it
            return@LaunchedEffect
        }
        val rendered = withContext(Dispatchers.IO) {
            session.render(pageNumber, maxWidthPx, maxHeightPx)
        }
        if (rendered != null) {
            cache[pageNumber] = rendered
            pageBitmap = rendered
        }
        // 预渲染相邻页，翻页时能立刻出图
        for (adjacent in intArrayOf(pageNumber + 1, pageNumber - 1)) {
            if (adjacent in 1..totalPages && !cache.containsKey(adjacent)) {
                val bmp = withContext(Dispatchers.IO) {
                    session.render(adjacent, maxWidthPx, maxHeightPx)
                }
                if (bmp != null) cache[adjacent] = bmp
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(if (isNightMode) Color(0xFF0F172A) else Color(0xFFF2EFE9))
            .clickable { onToggleChrome() }
            .padding(top = 72.dp, bottom = 78.dp, start = 12.dp, end = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            val bmp = pageBitmap
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "PDF 第 $pageNumber 页",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(12.dp))
                )
            } else {
                Text("正在渲染 PDF 第 $pageNumber 页…")
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onPrevPage,
                enabled = pageNumber > 1,
                shape = RoundedCornerShape(999.dp)
            ) {
                Text("上一页")
            }
            Text(
                text = "PDF 第 $pageNumber / $totalPages 页",
                style = MaterialTheme.typography.labelMedium
            )
            OutlinedButton(
                onClick = onNextPage,
                enabled = pageNumber < totalPages,
                shape = RoundedCornerShape(999.dp)
            ) {
                Text("下一页")
            }
        }
    }
}

@Composable
private fun QuoteAnnotationActionDialog(
    quote: String,
    onSaveHighlightNote: (note: String, colorHex: String) -> Unit,
    onMakeQaCard: (note: String) -> Unit,
    onMakeClozeCard: () -> Unit,
    onAskAiExplain: () -> Unit,
    onOpenQuoteImage: (note: String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = listOf(
        "#FDE047" to Color(0xFFFDE047),
        "#86EFAC" to Color(0xFF86EFAC),
        "#93C5FD" to Color(0xFF93C5FD),
        "#FDA4AF" to Color(0xFFFDA4AF)
    )
    var selectedColor by remember { mutableStateOf("#FDE047") }
    var noteInput by remember { mutableStateOf("") }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("书摘高亮与知识沉淀", style = MaterialTheme.typography.titleLarge)
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                ) {
                    Text(
                        text = "“${quote.take(160)}”",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("高亮色：", style = MaterialTheme.typography.labelMedium)
                    colors.forEach { (hex, c) ->
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(c)
                                .border(
                                    width = if (selectedColor == hex) 2.5.dp else 1.dp,
                                    color = if (selectedColor == hex) JoyReadPalette.PinePrimary else Color.Gray,
                                    shape = CircleShape
                                )
                                .clickable { selectedColor = hex }
                        )
                    }
                }

                OutlinedTextField(
                    value = noteInput,
                    onValueChange = { noteInput = it },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    label = { Text("批注思考（支持 #标签 与 [[双链概念]]）") }
                )

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("#核心概念 ", "#启发 ", "[[延伸思考]] ").forEach { token ->
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.clickable { noteInput += token }
                        ) {
                            Text(
                                text = "+ ${token.trim()}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                Button(
                    onClick = { onSaveHighlightNote(noteInput, selectedColor) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text("保存高亮与批注")
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { onMakeQaCard(noteInput) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = PaddingValues(vertical = 8.dp)
                    ) {
                        Text("转问答闪卡", style = MaterialTheme.typography.labelMedium)
                    }
                    OutlinedButton(
                        onClick = onMakeClozeCard,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = PaddingValues(vertical = 8.dp)
                    ) {
                        Text("转挖空闪卡", style = MaterialTheme.typography.labelMedium)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onAskAiExplain,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text("AI 深度精解", style = MaterialTheme.typography.labelMedium)
                    }
                    OutlinedButton(
                        onClick = { onOpenQuoteImage(noteInput) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text("生成金句图", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun TocBookmarksNotesDialog(
    chapters: List<LocalBookChapterEntity>,
    currentChapter: Int,
    bookmarks: List<LocalBookmarkEntity>,
    annotations: List<LocalAnnotationEntity>,
    onSelectChapter: (Int) -> Unit,
    onAddCurrentBookmark: () -> Unit,
    onSelectBookmark: (LocalBookmarkEntity) -> Unit,
    onDeleteBookmark: (Long) -> Unit,
    onConvertNoteToCard: (LocalAnnotationEntity) -> Unit,
    onShareNoteCard: (LocalAnnotationEntity) -> Unit,
    onDeleteNote: (LocalAnnotationEntity) -> Unit,
    onAddManualNote: () -> Unit,
    onDismiss: () -> Unit
) {
    var tab by remember { mutableIntStateOf(0) }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = tab == 0,
                            onClick = { tab = 0 },
                            label = { Text("目录(${chapters.size})") }
                        )
                        FilterChip(
                            selected = tab == 1,
                            onClick = { tab = 1 },
                            label = { Text("书签(${bookmarks.size})") }
                        )
                        FilterChip(
                            selected = tab == 2,
                            onClick = { tab = 2 },
                            label = { Text("笔记(${annotations.size})") }
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_close),
                            contentDescription = "关闭",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 180.dp, max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    when (tab) {
                        0 -> chapters.forEach { ch ->
                            val isCurrent = ch.chapterIndex == currentChapter
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (isCurrent) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectChapter(ch.chapterIndex) }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = ch.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "${ch.wordCount}字",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        1 -> {
                            OutlinedButton(
                                onClick = onAddCurrentBookmark,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Text("+ 添加当前章节书签")
                            }
                            if (bookmarks.isEmpty()) {
                                Text(
                                    text = "暂无书签，点击上方按钮或阅读器右上角书签图标即可添加。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            bookmarks.forEach { bm ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onSelectBookmark(bm) }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(bm.label, style = MaterialTheme.typography.titleSmall)
                                            if (bm.snippet.isNotBlank()) {
                                                Text(bm.snippet, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                                            }
                                        }
                                        TextButton(onClick = { onDeleteBookmark(bm.bookmarkId) }) {
                                            Text("移除", color = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                            }
                        }

                        else -> {
                            OutlinedButton(
                                onClick = onAddManualNote,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Text("+ 新建本章摘录批注")
                            }
                            if (annotations.isEmpty()) {
                                Text(
                                    text = "暂无笔记。长按正文划选文字或点击上方按钮即可记录书摘与 #标签。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            annotations.forEach { anno ->
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "第 ${anno.chapterIndex} 章",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        if (anno.quoteText.isNotBlank()) {
                                            Text("“${anno.quoteText}”", style = MaterialTheme.typography.bodySmall)
                                        }
                                        if (anno.noteContent.isNotBlank()) {
                                            Text("批注：${anno.noteContent}", style = MaterialTheme.typography.bodyMedium)
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            Text(
                                                text = "转闪卡",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.clickable { onConvertNoteToCard(anno) }
                                            )
                                            Text(
                                                text = "金句图",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.secondary,
                                                modifier = Modifier.clickable { onShareNoteCard(anno) }
                                            )
                                            Text(
                                                text = "删除",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.clickable { onDeleteNote(anno) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InBookSearchModal(
    chapters: List<LocalBookChapterEntity>,
    onSearchFullBook: (suspend (String) -> List<InBookSearcher.SearchHit>)? = null,
    onJumpToChapter: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    var keyword by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<InBookSearcher.SearchHit>>(emptyList()) }

    LaunchedEffect(chapters, keyword) {
        val q = keyword.trim()
        if (q.isEmpty()) {
            hits = emptyList()
        } else {
            delay(150L)
            hits = if (onSearchFullBook != null) {
                onSearchFullBook(q)
            } else {
                val docs = chapters.map {
                    InBookSearcher.ChapterDoc(it.chapterIndex, it.title, it.startLocator, it.plainText)
                }
                InBookSearcher.search(docs, q)
            }
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("书内全文检索", style = MaterialTheme.typography.titleLarge)
                    IconButton(onClick = onDismiss) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_close),
                            contentDescription = "关闭",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                OutlinedTextField(
                    value = keyword,
                    onValueChange = { keyword = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    placeholder = { Text("输入关键词检索本书所有章节...") }
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 100.dp, max = 300.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (keyword.isBlank()) {
                        Text(
                            text = "离线检索全书章节并定位上下文高亮片段。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else if (hits.isEmpty()) {
                        Text(
                            text = "本书未检索到“$keyword”。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        hits.forEach { hit ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onJumpToChapter(hit.chapterIndex) }
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(
                                        text = "${hit.title}（命中 ${hit.matchCount} 处）",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(hit.snippet, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PomodoroControlModal(
    snapshot: PomodoroTimerEngine.Snapshot,
    onSelectMinutes: (Int) -> Unit,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("番茄心流专注计时", style = MaterialTheme.typography.titleLarge)
                Text(
                    text = "累计完成 3 次番茄专注即可点亮「专注达人」勋章",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = snapshot.formattedTime,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(15, 25, 45).forEach { mins ->
                        FilterChip(
                            selected = snapshot.focusMinutes == mins,
                            onClick = { onSelectMinutes(mins) },
                            label = { Text("${mins}分钟") }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onReset,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text("重置")
                    }
                    Button(
                        onClick = {
                            if (snapshot.phase == PomodoroTimerEngine.Phase.FOCUS) onPause() else onStart()
                        },
                        modifier = Modifier.weight(1.3f),
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(if (snapshot.phase == PomodoroTimerEngine.Phase.FOCUS) "暂停计时" else "开始专注")
                    }
                }
            }
        }
    }
}

@Composable
private fun AiCompanionModal(
    bookTitle: String,
    chapterIndex: Int,
    session: AiCompanionSessionUi,
    onTriggerScene: (sceneType: String, question: String) -> Unit,
    onSaveAsFlashcard: () -> Unit,
    onDismiss: () -> Unit
) {
    var customQuestion by remember { mutableStateOf("") }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("AI 章节语境伴读", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = "《$bookTitle》第 $chapterIndex 章 · Top-3 原文切片防幻觉溯源",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_close),
                            contentDescription = "关闭",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        "SUMMARY" to "本章精要",
                        "MINDMAP" to "结构提纲",
                        "EXPLAIN" to "核心精解"
                    ).forEach { (scene, label) ->
                        FilterChip(
                            selected = session.sceneType == scene,
                            onClick = { onTriggerScene(scene, "") },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 260.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (session.answer.isBlank() && session.loading) {
                            Text("正在检索原文切片并流式生成回答…", style = MaterialTheme.typography.bodySmall)
                        } else if (session.answer.isBlank()) {
                            Text("点击上方快捷模式或在下方输入问题，AI 将严格依据当前书籍原文作答并标注章节出处。", style = MaterialTheme.typography.bodySmall)
                        } else {
                            // BUG-31：降级到本地摘要时明确标注，避免被当成 AI 生成的回答
                            session.notice?.let { notice ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = JoyReadPalette.AmberSoft
                                ) {
                                    Text(
                                        text = notice,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = JoyReadPalette.AmberInk,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                            Text(session.answer, style = MaterialTheme.typography.bodyMedium)
                        }

                        if (session.citations.isNotEmpty()) {
                            Text(
                                text = "引用出处：" + session.citations.joinToString("、"),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = customQuestion,
                        onValueChange = { customQuestion = it },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        placeholder = { Text("基于本章内容提问...") }
                    )
                    Button(
                        onClick = {
                            if (customQuestion.isNotBlank()) {
                                onTriggerScene("QA", customQuestion)
                                customQuestion = ""
                            }
                        },
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("提问")
                    }
                }

                if (session.answer.isNotBlank() && !session.loading) {
                    OutlinedButton(
                        onClick = onSaveAsFlashcard,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text("一键将 AI 解析转存为 SM-2 记忆闪卡")
                    }
                }
            }
        }
    }
}

private fun parseInitialChapter(locator: String): Int {
    Regex("""\[ch(\d+)]""").find(locator)?.groupValues?.get(1)?.toIntOrNull()?.let { return it.coerceAtLeast(1) }
    Regex("""txt:c=(\d+)""").find(locator)?.groupValues?.get(1)?.toIntOrNull()?.let { return it.coerceAtLeast(1) }
    Regex("""pdf:p=(\d+)""").find(locator)?.groupValues?.get(1)?.toIntOrNull()?.let { return it.coerceAtLeast(1) }
    return 1
}

@Composable
private fun ReaderDockItem(
    @DrawableRes iconRes: Int,
    label: String,
    active: Boolean,
    accentColor: Color,
    fgColor: Color,
    onClick: () -> Unit
) {
    val tint = if (active) accentColor else fgColor.copy(alpha = 0.8f)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(horizontal = 6.dp, vertical = 4.dp)
    ) {
        Icon(
            painter = painterResource(id = iconRes),
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(19.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun ReaderToggleChip(
    label: String,
    active: Boolean,
    accentColor: Color,
    baseFg: Color,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (active) accentColor.copy(alpha = 0.16f) else baseFg.copy(alpha = 0.06f),
        border = BorderStroke(
            width = 1.dp,
            color = if (active) accentColor else baseFg.copy(alpha = 0.18f)
        ),
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable { onClick() }
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (active) accentColor else baseFg,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        )
    }
}

/** D4：Compose 里拿到的 Context 常常是 ContextWrapper，需要逐层解包才能取到 Activity。 */
private fun android.content.Context.findActivity(): android.app.Activity? {
    var ctx: android.content.Context = this
    while (ctx is android.content.ContextWrapper) {
        if (ctx is android.app.Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}
