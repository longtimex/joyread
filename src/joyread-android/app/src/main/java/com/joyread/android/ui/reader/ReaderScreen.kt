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
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.material3.SliderDefaults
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
import androidx.core.content.ContextCompat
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
import com.joyread.android.ui.theme.JoyReadDimens

/**
 * BUG-13：渲染器就绪看门狗的等待时长。
 * 3 秒太短 —— 低端机首次初始化 WebView 内核经常要 5 秒以上，一进来就被判死，
 * 于是“降级”变成了默认体验。放宽到 8 秒，配合「隐藏而非移除」的兜底策略。
 */
private const val WEBVIEW_READY_TIMEOUT_MS = 8_000L

/** 读速上限（字/分）：两次结算之间的前进字数超过「活跃时长 × 该速度」视为跳章而非阅读。 */
private const val MAX_PLAUSIBLE_CPM = 1500L

/**
 * 当前阅读位置换算成「全书第几个字」。
 * 渲染器回报的 progressPct 是全书进度：((章序号 - 1 + 章内比例) / 总章数) × 100，这里反解出章内比例。
 */
private fun readingWordPosition(
    chapters: List<LocalBookChapterEntity>,
    chapterIndex: Int,
    bookPct: Double
): Long {
    var before = 0L
    var current = 0
    for (c in chapters) {
        when {
            c.chapterIndex < chapterIndex -> before += c.wordCount.coerceAtLeast(0)
            c.chapterIndex == chapterIndex -> current = c.wordCount.coerceAtLeast(0)
        }
    }
    val ratio = (bookPct / 100.0 * chapters.size - (chapterIndex - 1)).coerceIn(0.0, 1.0)
    return before + (current * ratio).toLong()
}

/** 渲染进程崩溃后已被销毁的 WebView 的标记。 */
private const val RENDERER_GONE_TAG = "joyread_renderer_gone"

/** 同一本书 WebView 渲染进程最多重建次数，超过后改用原生排版，避免崩溃循环。 */
private const val MAX_RENDERER_RESTARTS = 3

/**
 * 系统 WebView 缺失、被禁用或正在后台更新时，构造函数会抛
 * MissingWebViewPackageException / AndroidRuntimeException 等异常。
 * 这发生在 AndroidView 的 factory 里，没有任何上层能接住，表现为「一打开书就闪退」。
 */
private fun tryCreateReaderWebView(ctx: Context): WebView? = try {
    WebView(ctx)
} catch (t: Throwable) {
    android.util.Log.e("JoyReadReader", "创建 WebView 失败，降级原生排版", t)
    runCatching {
        ReaderDiagnostics.record(
            "WEBVIEW_CREATE_FAIL",
            ReaderDiagnostics.environment() + mapOf(
                "type" to t.javaClass.simpleName,
                "msg" to (t.message ?: "-")
            )
        )
    }
    null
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
    onReadingHeartbeat: (deltaSeconds: Int, wordsRead: Int, speedSampleCpm: Int) -> Unit = { _, _, _ -> },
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
    // WebView 提供方缺失或正在后台更新时 new WebView() 会直接抛异常，标记后改走原生排版
    var webViewUnavailable by remember(bookId) { mutableStateOf(false) }
    var activeFullChapter by remember(bookId) { mutableStateOf<LocalBookChapterEntity?>(null) }
    var lastInteractionMillis by remember(bookId) { mutableLongStateOf(System.currentTimeMillis()) }

    // 按需单章加载正文（避免一次性将全书几百章 HTML 读入内存导致 SQLite CursorWindow 2MB 崩溃）
    LaunchedEffect(bookId, currentChapter, chapters.size) {
        if (chapters.isEmpty()) {
            activeFullChapter = null
        } else {
            val outline = chapters.firstOrNull { it.chapterIndex == currentChapter } ?: chapters.first()
            // 数据库读取可能抛 SQLiteException，异常逃出 LaunchedEffect 会直接崩进程，
            // 这里降级为使用目录投影自带的摘要文本，正文区仍可显示内容
            val full = runCatching { onLoadFullChapter(outline.chapterIndex) }
                .onFailure { e ->
                    android.util.Log.e("JoyReadReader", "单章加载失败 ch=${outline.chapterIndex}", e)
                    runCatching {
                        ReaderDiagnostics.record(
                            "CHAPTER_LOAD_FAIL",
                            mapOf(
                                "bookId" to bookId,
                                "ch" to outline.chapterIndex,
                                "msg" to (e.message ?: "-")
                            )
                        )
                    }
                }
                .getOrNull()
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
            // BUG-14：旋转屏幕、分屏等配置变更重建时保留后台朗读，否则听书会被打断。
            // 注意阅读器只是同一个 Activity 里的一个 Composable，返回书架时 Activity 并不会 finish，
            // 原来按 isFinishing 判断，返回书架后朗读不停，服务还攥着已销毁界面的回调，
            // 读完一章会用旧书的状态去「翻页」并写进度。改为：只要不是配置变更就停止并解绑回调。
            val activity = context.findActivity()
            if (activity == null || !activity.isChangingConfigurations) {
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
                "window.joyRead && window.joyRead.renderSingleChapter(${ch.chapterIndex}, $totalCh, $qLoc, $qHtml, false);"
            ) { _ ->
                // 注入后回读正文实际字数。若渲染器没接住（JS 异常、接口缺失、
                // 内容被消毒成空），viewer 里会只剩占位符甚至空白，
                // 用户看到的就是「书打开了但没有字」。此时自动切原生渲染兜底。
                webViewRef?.evaluateJavascript(
                    "(function(){var v=document.getElementById('viewer');" +
                        "return (v&&v.innerText)?v.innerText.trim().length:0;})()"
                ) { raw ->
                    val renderedChars = raw?.trim('"')?.toIntOrNull() ?: 0
                    if (renderedChars < 10) {
                        android.util.Log.w(
                            "JoyReadReader",
                            "渲染器输出正文过短($renderedChars 字)，降级原生渲染 ch=${ch.chapterIndex}"
                        )
                        runCatching {
                            ReaderDiagnostics.record(
                                "RENDER_EMPTY",
                                mapOf(
                                    "bookId" to bookId,
                                    "ch" to ch.chapterIndex,
                                    "chars" to renderedChars,
                                    "htmlLen" to htmlToRender.length
                                )
                            )
                        }
                        webViewFailed = true
                    }
                }
            }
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
    val latestHeartbeat by rememberUpdatedState(onReadingHeartbeat)
    val latestChapters by rememberUpdatedState(chapters)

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
    // 字数改为真实统计：按「章节字数 + 当前章内阅读位置」算出读到第几个字，
    // 只计向前读过的部分；往回翻、跳章（TOC / 进度条，增量快到不可能是真读）都不计入。
    // PDF 的章节字数是占位值，不统计字数和读速，只记时长。
    var countedWordPos by remember(bookId) { mutableLongStateOf(-1L) }
    var activeSecSinceCount by remember(bookId) { mutableIntStateOf(0) }
    LaunchedEffect(bookId, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(15_000L)
                val idleMs = System.currentTimeMillis() - lastInteractionMillis
                if (idleMs <= 180_000L) {
                    var words = 0
                    var speedSample = 0
                    val chs = latestChapters
                    if (!isPdfMode && chs.isNotEmpty()) {
                        val pos = readingWordPosition(chs, currentChapter, currentPct)
                        activeSecSinceCount += 15
                        if (countedWordPos < 0L) {
                            countedWordPos = pos
                            activeSecSinceCount = 0
                        } else {
                            val delta = pos - countedWordPos
                            val ceiling = activeSecSinceCount.toLong() * MAX_PLAUSIBLE_CPM / 60
                            when {
                                delta == 0L -> Unit // 原地阅读，继续累计时长，等到位置前进再结算
                                delta < 0L || delta > ceiling -> {
                                    // 往回翻或跳章：重新定基准，不计字数
                                    countedWordPos = pos
                                    activeSecSinceCount = 0
                                }
                                else -> {
                                    words = delta.toInt()
                                    // 连续阅读满 1 分钟才产生读速样本，太短的片段误差太大
                                    if (activeSecSinceCount >= 60) {
                                        speedSample = (delta * 60 / activeSecSinceCount).toInt()
                                    }
                                    countedWordPos = pos
                                    activeSecSinceCount = 0
                                }
                            }
                        }
                    }
                    latestHeartbeat(15, words, speedSample)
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
                // WebView 可能只是当时在更新，用户手动切回时再尝试创建一次
                webViewUnavailable = false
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
        } else if (preferNativeEngine || webViewUnavailable) {
            // 用户主动切到原生引擎（或系统 WebView 不可用）：此时可以释放 WebView 省内存
            nativeFallbackContent(preferNativeEngine)
        } else {
            Box(modifier = Modifier.fillMaxSize()) {
            // A3：渲染进程崩溃后通过递增 generation 重建 WebView
            key(rendererGeneration) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    tryCreateReaderWebView(ctx)?.apply {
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
                                        // 先打标记，onRelease 看到后不再二次 stopLoading/destroy
                                        it.tag = RENDERER_GONE_TAG
                                        (it.parent as? ViewGroup)?.removeView(it)
                                        it.destroy()
                                    }
                                } catch (_: Exception) {
                                }
                                webViewRef = null
                                rendererReady = false
                                webViewFailed = true
                                if (rendererGeneration + 1 >= MAX_RENDERER_RESTARTS) {
                                    // 同一本书渲染进程反复崩溃（多半是某章 HTML 过大导致内存不足），
                                    // 再重建只会无限循环，直接切原生排版，用户仍可在设置里手动切回
                                    ReaderDiagnostics.record(
                                        "render_crash_loop",
                                        mapOf("bookId" to bookId, "generation" to rendererGeneration)
                                    )
                                    preferNativeEngine = true
                                } else {
                                    // 换一代 WebView 重建
                                    rendererGeneration += 1
                                }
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
                    } ?: android.view.View(ctx).also {
                        // 创建失败：放一个空 View 占位，下一帧切到原生排版
                        webViewUnavailable = true
                    }
                },
                update = { view ->
                    val webView = view as? WebView ?: return@AndroidView
                    if (rendererReady) {
                        webView.evaluateJavascript(
                            "window.joyRead && window.joyRead.applyTheme('${readerTheme.bgHex}', '${readerTheme.fgHex}', $fontSizeSp, $lineHeight, $dyslexiaFriendly);",
                            null
                        )
                    }
                },
                onRelease = { view ->
                    val webView = view as? WebView ?: return@AndroidView
                    if (webViewRef === webView) webViewRef = null
                    // 渲染进程崩溃时 onRenderProcessGone 已经销毁过这个实例，不能再碰它
                    if (webView.tag != RENDERER_GONE_TAG) {
                        runCatching {
                            webView.stopLoading()
                            webView.removeJavascriptInterface("JoyReadBridge")
                            webView.destroy()
                        }
                    }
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
            enter = slideInVertically(animationSpec = tween(220)) { -it / 2 } + fadeIn(tween(200)),
            exit = slideOutVertically(animationSpec = tween(180)) { -it / 2 } + fadeOut(tween(160)),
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
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = accentColor.copy(alpha = 0.14f),
                                    border = BorderStroke(0.75.dp, accentColor.copy(alpha = 0.35f)),
                                    modifier = Modifier
                                        .padding(end = 8.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .clickable { onOpen72hRecap() }
                                ) {
                                    Text(
                                        text = "回顾",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = accentColor,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                    )
                                }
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
                            modifier = Modifier.padding(JoyReadDimens.cardPadding),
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
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .width(3.dp)
                                                .height(22.dp)
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(accentColor.copy(alpha = 0.7f))
                                        )
                                        Text(
                                            text = "${ch.title}：${ch.summaryText.ifBlank { ch.plainText.take(72) }}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = readerTheme.chromeFg,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // ==================== 学术脚注悬浮预览卡片（创新点六） ====================
        AnimatedVisibility(
            visible = activeFootnoteText != null,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(140)),
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 24.dp)
                .fillMaxWidth()
        ) {
            activeFootnoteText?.let { note ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF0E2030)),
                    border = BorderStroke(1.dp, Color(0xFF2DD4BF).copy(alpha = 0.35f)),
                    elevation = CardDefaults.cardElevation(defaultElevation = 12.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(JoyReadDimens.cardPadding),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF5EEAD4))
                                )
                                Text(
                                    text = "原文学术注释",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color(0xFF5EEAD4),
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = Color.White.copy(alpha = 0.1f),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable { activeFootnoteText = null }
                            ) {
                                Text(
                                    text = "收起",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFFFBBF24),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                        Text(
                            text = note,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFFF1F5F9)
                        )
                    }
                }
            }
        }

        // ==================== 底部抽屉（排版护眼 / 听书与白噪音互斥台 / 五联主控坞） ====================
        AnimatedVisibility(
            visible = showChrome,
            enter = slideInVertically(animationSpec = tween(220)) { it / 2 } + fadeIn(tween(200)),
            exit = slideOutVertically(animationSpec = tween(180)) { it / 2 } + fadeOut(tween(160)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // D8：全书进度滑杆（半透明圆角胶囊容器，避免直接悬浮在正文文字上干扰视觉）
                if (!isPdfMode && totalChapters > 1) {
                    var dragChapter by remember(currentChapter, totalChapters) {
                        mutableFloatStateOf(currentChapter.toFloat())
                    }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                        shape = RoundedCornerShape(999.dp),
                        color = readerTheme.chromeBg.copy(alpha = 0.94f),
                        border = BorderStroke(0.75.dp, readerTheme.chromeFg.copy(alpha = 0.1f)),
                        shadowElevation = 3.dp
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "第 ${dragChapter.toInt().coerceIn(1, totalChapters)}/$totalChapters 章",
                                style = MaterialTheme.typography.labelSmall,
                                color = readerTheme.chromeFg,
                                fontWeight = FontWeight.SemiBold
                            )
                            Slider(
                                value = dragChapter,
                                onValueChange = { dragChapter = it },
                                onValueChangeFinished = {
                                    val target = dragChapter.toInt().coerceIn(1, totalChapters)
                                    if (target != currentChapter) jumpToChapter(target)
                                },
                                valueRange = 1f..totalChapters.toFloat(),
                                colors = SliderDefaults.colors(
                                    thumbColor = accentColor,
                                    activeTrackColor = accentColor,
                                    inactiveTrackColor = readerTheme.chromeFg.copy(alpha = 0.16f)
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 8.dp)
                            )
                            Text(
                                text = "${"%.0f".format(currentPct)}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = accentColor,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                AnimatedVisibility(
                    visible = showStyleSheet,
                    enter = expandVertically(tween(200)) + fadeIn(tween(180)),
                    exit = shrinkVertically(tween(160)) + fadeOut(tween(140))
                ) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = readerTheme.chromeBg),
                        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
                        border = BorderStroke(0.75.dp, readerTheme.chromeFg.copy(alpha = 0.12f))
                    ) {
                        Column(
                            modifier = Modifier.padding(JoyReadDimens.cardPadding),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            // 5 套纸感与夜读护眼主题色盘（适配 360dp 窄屏，单行均匀分布）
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
                                            .weight(1f)
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable {
                                                readerTheme = themeItem
                                                onSavePreference(themeItem.name, null, null, null, null)
                                            }
                                            .padding(horizontal = 2.dp, vertical = 4.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(32.dp)
                                                .clip(CircleShape)
                                                .background(themeItem.swatchColor)
                                                .border(
                                                    width = if (selected) 2.5.dp else 1.dp,
                                                    color = if (selected) accentColor else Color.Gray.copy(alpha = 0.38f),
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
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                            color = if (selected) accentColor else readerTheme.chromeFg.copy(alpha = 0.8f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            HorizontalDivider(color = readerTheme.chromeFg.copy(alpha = 0.08f))

                            // 字号与行距双控行（空间充裕，绝不挤压换行）
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            fontSizeSp = (fontSizeSp - 1).coerceAtLeast(13)
                                            onSavePreference(null, fontSizeSp, null, null, null)
                                        },
                                        modifier = Modifier
                                            .width(44.dp)
                                            .height(JoyReadDimens.buttonHeightCompact),
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = JoyReadDimens.buttonContentPaddingCompact
                                    ) {
                                        Text("A-", color = readerTheme.chromeFg, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Text(
                                        text = "${fontSizeSp}sp",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = readerTheme.chromeFg,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.width(42.dp)
                                    )
                                    OutlinedButton(
                                        onClick = {
                                            fontSizeSp = (fontSizeSp + 1).coerceAtMost(28)
                                            onSavePreference(null, fontSizeSp, null, null, null)
                                        },
                                        modifier = Modifier
                                            .width(44.dp)
                                            .height(JoyReadDimens.buttonHeightCompact),
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = JoyReadDimens.buttonContentPaddingCompact
                                    ) {
                                        Text("A+", color = readerTheme.chromeFg, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    listOf(
                                        1.60f to "紧凑",
                                        1.88f to "舒朗",
                                        2.15f to "宽松"
                                    ).forEach { (lhVal, lhLabel) ->
                                        ReaderToggleChip(
                                            label = lhLabel,
                                            active = kotlin.math.abs(lineHeight - lhVal) < 0.08f,
                                            accentColor = accentColor,
                                            baseFg = readerTheme.chromeFg,
                                            onClick = {
                                                lineHeight = lhVal
                                                onSavePreference(null, null, lhVal, null, null)
                                            }
                                        )
                                    }
                                }
                            }

                            // 护眼与交互偏好胶囊条（横向流畅滚动，兼容 360dp 窄屏）
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                item {
                                    ReaderToggleChip(
                                        label = if (dyslexiaFriendly) "宽字距 · 开" else "宽字距",
                                        active = dyslexiaFriendly,
                                        accentColor = accentColor,
                                        baseFg = readerTheme.chromeFg,
                                        onClick = {
                                            dyslexiaFriendly = !dyslexiaFriendly
                                            onSavePreference(null, null, null, dyslexiaFriendly, null)
                                        }
                                    )
                                }
                                item {
                                    ReaderToggleChip(
                                        label = if (warmFilterAlpha > 0f) {
                                            "琥珀柔光 ${(warmFilterAlpha * 100).toInt()}%"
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
                                }
                                item {
                                    ReaderToggleChip(
                                        label = if (preferNativeEngine) "原生排版 · 开" else "原生排版",
                                        active = preferNativeEngine,
                                        accentColor = accentColor,
                                        baseFg = readerTheme.chromeFg,
                                        onClick = { preferNativeEngine = !preferNativeEngine }
                                    )
                                }
                                item {
                                    // BUG-12：音量键翻页开关。听书/白噪音播放时无论开关如何都让位给系统音量。
                                    ReaderToggleChip(
                                        label = if (volumeKeyTurn) "音量键翻页 · 开" else "音量键翻页",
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
                AnimatedVisibility(
                    visible = showAudioSheet,
                    enter = expandVertically(tween(200)) + fadeIn(tween(180)),
                    exit = shrinkVertically(tween(160)) + fadeOut(tween(140))
                ) {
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
                            modifier = Modifier.padding(JoyReadDimens.cardPadding),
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
                                                // 前台服务必须用 startForegroundService 启动；
                                                // 用 startService 在后台场景会抛 IllegalStateException，
                                                // 即使被 catch，服务也起不来，表现为「点了没声音」或直接闪退
                                                val started = runCatching {
                                                    ContextCompat.startForegroundService(
                                                        context,
                                                        Intent(context, TtsReaderService::class.java)
                                                    )
                                                }.onFailure { e ->
                                                    android.util.Log.e("JoyReadReader", "启动听书服务失败", e)
                                                    runCatching {
                                                        ReaderDiagnostics.record(
                                                            "TTS_START_FAIL",
                                                            mapOf("msg" to (e.message ?: "-"))
                                                        )
                                                    }
                                                }.isSuccess
                                                ttsPlaying = started
                                                if (started) {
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
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ReaderDockItem(
                            iconRes = R.drawable.ic_toc_list,
                            label = "目录",
                            active = showTocDrawer,
                            accentColor = accentColor,
                            fgColor = readerTheme.chromeFg,
                            modifier = Modifier.weight(1f),
                            onClick = { showTocDrawer = true }
                        )

                        ReaderDockItem(
                            iconRes = R.drawable.ic_palette,
                            label = "排版",
                            active = showStyleSheet,
                            accentColor = accentColor,
                            fgColor = readerTheme.chromeFg,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                showStyleSheet = !showStyleSheet
                                if (showStyleSheet) showAudioSheet = false
                            }
                        )

                        val isFocusActive = pomodoroSnapshot.phase == PomodoroTimerEngine.Phase.FOCUS
                        ReaderDockItem(
                            iconRes = R.drawable.ic_timer,
                            label = if (isFocusActive) pomodoroSnapshot.formattedTime else "专注",
                            active = isFocusActive,
                            accentColor = JoyReadPalette.AmberGold,
                            fgColor = readerTheme.chromeFg,
                            modifier = Modifier.weight(1f),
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
                                else -> "听书"
                            },
                            active = showAudioSheet || ttsPlaying || activeAmbience != AmbiencePreset.NONE,
                            accentColor = accentColor,
                            fgColor = readerTheme.chromeFg,
                            modifier = Modifier.weight(1f),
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
                            modifier = Modifier.height(38.dp),
                            shape = RoundedCornerShape(999.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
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
                            Text(" AI伴读", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
        AnimatedVisibility(
            visible = eyeCarePromptVisible,
            enter = fadeIn(tween(220)),
            exit = fadeOut(tween(160))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.48f)),
                contentAlignment = Alignment.Center
            ) {
                Card(
                    modifier = Modifier
                        .padding(26.dp)
                        .fillMaxWidth(),
                    shape = RoundedCornerShape(26.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                    elevation = CardDefaults.cardElevation(defaultElevation = 10.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(JoyReadDimens.cardPadding),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_sparkles),
                                    contentDescription = "护眼提醒",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Column {
                                Text("温情护眼轻提醒", style = MaterialTheme.typography.titleLarge)
                                Text(
                                    text = "已连续专注阅读 $eyeCareDelayMin 分钟",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        Text(
                            text = "建议抬头远眺 6 米外绿植或窗外景色 2 分钟，舒缓睫状肌疲劳后再继续精彩章节。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = {
                                    eyeCarePromptVisible = false
                                    eyeCareDelayMin = 15
                                    eyeCareCycleKey += 1
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(JoyReadDimens.buttonHeight),
                                shape = RoundedCornerShape(999.dp),
                                contentPadding = JoyReadDimens.buttonContentPadding
                            ) {
                                Text("稍后再提醒", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Button(
                                onClick = {
                                    eyeCarePromptVisible = false
                                    eyeCareDelayMin = 45
                                    eyeCareCycleKey += 1
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(JoyReadDimens.buttonHeight),
                                shape = RoundedCornerShape(999.dp),
                                contentPadding = JoyReadDimens.buttonContentPadding
                            ) {
                                Text("已休息继续", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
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

private fun parseInitialChapter(locator: String): Int {
    Regex("""\[ch(\d+)]""").find(locator)?.groupValues?.get(1)?.toIntOrNull()?.let { return it.coerceAtLeast(1) }
    Regex("""txt:c=(\d+)""").find(locator)?.groupValues?.get(1)?.toIntOrNull()?.let { return it.coerceAtLeast(1) }
    Regex("""pdf:p=(\d+)""").find(locator)?.groupValues?.get(1)?.toIntOrNull()?.let { return it.coerceAtLeast(1) }
    return 1
}

private fun android.content.Context.findActivity(): android.app.Activity? {
    var ctx: android.content.Context = this
    while (ctx is android.content.ContextWrapper) {
        if (ctx is android.app.Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}
