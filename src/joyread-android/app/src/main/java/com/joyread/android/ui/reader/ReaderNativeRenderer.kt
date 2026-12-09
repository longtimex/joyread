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
import androidx.compose.foundation.lazy.LazyColumn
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

/** B2：原生兜底渲染与 PDF 页渲染（从 ReaderScreen 拆出）。 */

private const val MAX_CACHED_PDF_PAGES = 4

@Composable
internal fun NativeChapterTextFallback(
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

            // B2：长章节用 LazyColumn 惰性布局 —— 原来一次性把所有段落都组合出来，
            // 上万字章节滚动会明显掉帧。标题/分隔线/翻章栏各算一个 item。
            SelectionContainer {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 24.dp, end = 24.dp, top = 86.dp, bottom = 118.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item(key = "chapter_title") {
                        Text(
                            text = chapter.title,
                            color = theme.chromeFg,
                            fontSize = (fontSizeSp * 1.24f).sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = (fontSizeSp * 1.45f).sp
                        )
                    }

                    item(key = "divider") {
                        HorizontalDivider(color = theme.chromeFg.copy(alpha = 0.14f))
                    }

                    if (paragraphs.isEmpty()) {
                        item(key = "empty") {
                            Text(
                                text = "本章暂无可显示的正文内容。",
                                color = theme.chromeFg,
                                fontSize = fontSizeSp.sp,
                                lineHeight = (fontSizeSp * lineHeight).sp
                            )
                        }
                    } else {
                        items(paragraphs.size) { index ->
                            Text(
                                text = "\u3000\u3000${paragraphs[index]}",
                                color = theme.chromeFg,
                                fontSize = fontSizeSp.sp,
                                lineHeight = (fontSizeSp * lineHeight).sp,
                                letterSpacing = if (dyslexiaFriendly) 1.5.sp else 0.2.sp
                            )
                        }
                    }

                    item(key = "spacer") { Spacer(modifier = Modifier.height(12.dp)) }

                    // 章节末尾内联翻章与摘录控制栏（绝不与底部常驻工具坞重叠遮挡）
                    item(key = "chapter_nav") {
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
}

/** BUG-24：转义实现放在 HtmlEscape 里，便于单元测试。 */
internal fun escapeHtml(raw: String): String = com.joyread.android.domain.parser.HtmlEscape.text(raw)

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
internal fun NativePdfPageRenderer(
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

