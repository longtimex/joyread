package com.joyread.android.ui.reader

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.joyread.android.data.local.LocalBookChapterEntity
import com.joyread.android.ui.theme.JoyReadPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.foundation.layout.widthIn
import com.joyread.android.ui.theme.JoyReadAdaptive
import com.joyread.android.ui.theme.JoyReadDimens
import androidx.compose.ui.text.style.TextOverflow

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
    val accent = if (theme == AndroidReaderTheme.OLED) Color(0xFF2DD4BF) else JoyReadPalette.PinePrimary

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
                    fontFamily = FontFamily.Serif,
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
                OutlinedButton(onClick = onSwitchToWebEngine, shape = RoundedCornerShape(999.dp), modifier = Modifier.height(JoyReadDimens.buttonHeightCompact), contentPadding = JoyReadDimens.buttonContentPaddingCompact) {
                    Text("切换 Web 精排重试", color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        } else {
            val paragraphs = remember(chapter.plainText) {
                chapter.plainText
                    .split(Regex("\n+"))
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
            }

            // 宽屏下正文限宽居中，左右留白随屏幕宽度调整
            val readerHPad = JoyReadAdaptive.readerHorizontalPadding()
            // B2：长章节用 LazyColumn 惰性布局，标题/装饰线/段落/翻章栏按需组合，长文滚动丝滑不掉帧
            SelectionContainer(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .widthIn(max = JoyReadAdaptive.readerMaxWidth)
                    .fillMaxSize()
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = readerHPad, end = readerHPad, top = 88.dp, bottom = 124.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    item(key = "chapter_header") {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "CHAPTER ${chapter.chapterIndex.toString().padStart(2, '0')} · 共 $totalChapters 章",
                                color = accent.copy(alpha = 0.85f),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 1.6.sp
                            )
                            Text(
                                text = chapter.title,
                                color = theme.chromeFg,
                                fontFamily = FontFamily.Serif,
                                fontSize = (fontSizeSp * 1.28f).sp,
                                fontWeight = FontWeight.Bold,
                                lineHeight = (fontSizeSp * 1.48f).sp
                            )
                        }
                    }

                    item(key = "divider") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(vertical = 2.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(26.dp)
                                    .height(2.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(accent.copy(alpha = 0.7f))
                            )
                            Box(
                                modifier = Modifier
                                    .size(4.dp)
                                    .clip(CircleShape)
                                    .background(JoyReadPalette.AmberGold.copy(alpha = 0.8f))
                            )
                            HorizontalDivider(
                                modifier = Modifier.weight(1f),
                                color = theme.chromeFg.copy(alpha = 0.12f)
                            )
                        }
                    }

                    if (paragraphs.isEmpty()) {
                        item(key = "empty") {
                            Text(
                                text = "本章暂无可显示的正文内容。",
                                color = theme.chromeFg,
                                fontFamily = FontFamily.Serif,
                                fontSize = fontSizeSp.sp,
                                lineHeight = (fontSizeSp * lineHeight).sp
                            )
                        }
                    } else {
                        items(paragraphs.size) { index ->
                            Text(
                                text = "\u3000\u3000${paragraphs[index]}",
                                color = theme.chromeFg,
                                fontFamily = FontFamily.Serif,
                                fontSize = fontSizeSp.sp,
                                lineHeight = (fontSizeSp * lineHeight).sp,
                                // 段落两端对齐，与 Web 排版引擎（text-align: justify）保持一致
                                textAlign = TextAlign.Justify,
                                letterSpacing = if (dyslexiaFriendly) 1.5.sp else 0.25.sp
                            )
                        }
                    }

                    item(key = "spacer") { Spacer(modifier = Modifier.height(14.dp)) }

                    // 章节末尾卡片式翻章与摘录栏（圆润呼吸感，与底部工具坞留足间距）
                    item(key = "chapter_nav") {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = theme.chromeBg.copy(alpha = 0.75f),
                            border = BorderStroke(0.75.dp, theme.chromeFg.copy(alpha = 0.1f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = onPrevPage,
                                    enabled = chapter.chapterIndex > 1,
                                    modifier = Modifier.height(JoyReadDimens.buttonHeightCompact),
                                    shape = RoundedCornerShape(999.dp),
                                    contentPadding = JoyReadDimens.buttonContentPaddingCompact
                                ) {
                                    Text("← 上一章", color = theme.chromeFg, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    TextButton(
                                        onClick = {
                                            onQuoteCurrentChapter(chapter.plainText.take(90).ifBlank { chapter.title })
                                        },
                                        modifier = Modifier.height(36.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                    ) {
                                        Text("摘录", color = accent, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }

                                    if (!isManualNativeMode) {
                                        TextButton(
                                            onClick = onSwitchToWebEngine,
                                            modifier = Modifier.height(36.dp),
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                        ) {
                                            Text("精排", color = theme.chromeFg.copy(alpha = 0.78f), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }

                                OutlinedButton(
                                    onClick = onNextPage,
                                    enabled = chapter.chapterIndex < totalChapters,
                                    modifier = Modifier.height(JoyReadDimens.buttonHeightCompact),
                                    shape = RoundedCornerShape(999.dp),
                                    contentPadding = JoyReadDimens.buttonContentPaddingCompact
                                ) {
                                    Text("下一章 →", color = theme.chromeFg, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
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
        } catch (_: OutOfMemoryError) {
            // 超大 PDF（扫描件、A0 图纸）打开时可能 OOM；Error 不会被 Exception 接住，
            // 一旦逃出 LaunchedEffect 就是直接闪退
            close()
            false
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
        } catch (_: OutOfMemoryError) {
            // 单页位图按 ARGB_8888 分配，A4 300dpi 扫描页可达 30MB+，低端机易 OOM
            null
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
 * 原生 PdfRenderer 高清位图分页渲染器（纸张质感阴影画框 + 悬浮翻页胶囊条）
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
    val maxWidthPx = metrics.widthPixels.coerceIn(720, 2160)
    val maxHeightPx = metrics.heightPixels.coerceIn(1024, 3240)

    val session = remember(pdfPath) { PdfSession(pdfPath) }
    DisposableEffect(pdfPath) {
        onDispose { session.close() }
    }

    val cache = remember(pdfPath) {
        object : LinkedHashMap<Int, Bitmap>(4, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Bitmap>?): Boolean = size > MAX_CACHED_PDF_PAGES
        }
    }

    var pageBitmap by remember(pdfPath) { mutableStateOf<Bitmap?>(null) }
    // 区分「正在渲染」与「渲染失败」：失败时不能一直显示加载中，也不能沿用上一页的位图
    var renderFailed by remember(pdfPath) { mutableStateOf(false) }

    LaunchedEffect(pdfPath, pageNumber) {
        renderFailed = false
        cache[pageNumber]?.let {
            pageBitmap = it
            return@LaunchedEffect
        }
        // 先清空，否则新页渲染失败时会继续显示上一页的画面，用户会以为翻页无效
        pageBitmap = null
        val rendered = withContext(Dispatchers.IO) {
            session.render(pageNumber, maxWidthPx, maxHeightPx)
        }
        if (rendered != null) {
            cache[pageNumber] = rendered
            pageBitmap = rendered
        } else {
            renderFailed = true
        }
        for (adjacent in intArrayOf(pageNumber + 1, pageNumber - 1)) {
            if (adjacent in 1..totalPages && !cache.containsKey(adjacent)) {
                val bmp = withContext(Dispatchers.IO) {
                    session.render(adjacent, maxWidthPx, maxHeightPx)
                }
                if (bmp != null) cache[adjacent] = bmp
            }
        }
    }

    val chromeBg = if (isNightMode) Color(0xFF131E2E) else Color.White
    val chromeFg = if (isNightMode) Color(0xFFE2E8F0) else Color(0xFF1E293B)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(if (isNightMode) Color(0xFF0B1220) else Color(0xFFECE8DF))
            .clickable { onToggleChrome() }
            .padding(top = 74.dp, bottom = 82.dp, start = 14.dp, end = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            val bmp = pageBitmap
            if (bmp != null) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    shadowElevation = 6.dp,
                    color = Color.White,
                    modifier = Modifier.shadow(6.dp, RoundedCornerShape(14.dp))
                ) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "PDF 第 $pageNumber 页",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(14.dp))
                    )
                }
            } else {
                Text(
                    text = if (renderFailed) {
                        "第 $pageNumber 页无法显示\nPDF 可能已加密、已损坏或页面过大"
                    } else {
                        "正在渲染 PDF 第 $pageNumber 页…"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = chromeFg.copy(alpha = 0.72f),
                    textAlign = TextAlign.Center
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(999.dp),
            color = chromeBg.copy(alpha = 0.94f),
            border = BorderStroke(0.75.dp, chromeFg.copy(alpha = 0.12f)),
            shadowElevation = 4.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onPrevPage,
                    enabled = pageNumber > 1,
                    modifier = Modifier
                        .width(96.dp)
                        .height(JoyReadDimens.buttonHeightCompact),
                    shape = RoundedCornerShape(999.dp),
                    contentPadding = JoyReadDimens.buttonContentPaddingCompact
                ) {
                    Text("← 上一页", style = MaterialTheme.typography.labelMedium, color = chromeFg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(
                    text = "第 $pageNumber / $totalPages 页",
                    style = MaterialTheme.typography.labelLarge,
                    color = chromeFg,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
                OutlinedButton(
                    onClick = onNextPage,
                    enabled = pageNumber < totalPages,
                    modifier = Modifier
                        .width(96.dp)
                        .height(JoyReadDimens.buttonHeightCompact),
                    shape = RoundedCornerShape(999.dp),
                    contentPadding = JoyReadDimens.buttonContentPaddingCompact
                ) {
                    Text("下一页 →", style = MaterialTheme.typography.labelMedium, color = chromeFg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
