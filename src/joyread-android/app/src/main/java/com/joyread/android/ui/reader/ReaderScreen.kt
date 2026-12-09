package com.joyread.android.ui.reader

import android.annotation.SuppressLint
import android.view.KeyEvent
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.joyread.android.R
import com.joyread.android.ui.theme.JoyReadPalette
import kotlinx.coroutines.delay
import org.json.JSONObject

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
    )
}

/**
 * Android 沉浸式混合阅读器界面（墨韵书香重构版：自适应纸感顶底栏、色卡抽屉、迷你听书台与金句闪卡浮层）
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ReaderScreen(
    bookId: Long,
    bookTitle: String,
    initialLocator: String,
    onProgressPersist: (locator: String, pct: Double, chapterIdx: Int) -> Unit,
    onBack: () -> Unit
) {
    var showChrome by remember(bookId) { mutableStateOf(true) }
    var showStyleSheet by remember(bookId) { mutableStateOf(false) }
    var showTtsBar by remember(bookId) { mutableStateOf(false) }
    var currentPct by remember(bookId) { mutableDoubleStateOf(10.0) }
    var currentChapter by remember(bookId) { mutableIntStateOf(1) }
    var readerTheme by remember { mutableStateOf(AndroidReaderTheme.PAPER) }
    var fontSizeSp by remember { mutableIntStateOf(18) }
    var dyslexiaFriendly by remember { mutableStateOf(false) }
    var ttsSpeed by remember { mutableFloatStateOf(1.0f) }
    var ttsSleepMin by remember { mutableIntStateOf(30) }
    var eyeCarePromptVisible by remember(bookId) { mutableStateOf(false) }
    var eyeCareCycleKey by remember(bookId) { mutableIntStateOf(0) }
    var eyeCareDelayMin by remember(bookId) { mutableIntStateOf(45) }
    var warmFilterAlpha by remember { mutableFloatStateOf(0f) }
    var pomodoroRunning by remember(bookId) { mutableStateOf(false) }
    var pomodoroRemainingSec by remember(bookId) { mutableIntStateOf(25 * 60) }
    var bookmarkedCount by remember(bookId) { mutableIntStateOf(0) }
    var selectedQuote by remember(bookId) { mutableStateOf<String?>(null) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var rendererReady by remember(bookId) { mutableStateOf(false) }

    // 45 分钟护眼轻提醒守护协程（支持用户选择 +15 分钟延后）
    LaunchedEffect(bookId, eyeCareCycleKey) {
        delay(eyeCareDelayMin * 60_000L)
        eyeCarePromptVisible = true
    }

    // 番茄钟专注倒计时协程
    LaunchedEffect(pomodoroRunning) {
        while (pomodoroRunning && pomodoroRemainingSec > 0) {
            delay(1000L)
            pomodoroRemainingSec -= 1
        }
        if (pomodoroRemainingSec == 0) {
            pomodoroRunning = false
            pomodoroRemainingSec = 25 * 60
        }
    }

    val isDarkReader = readerTheme == AndroidReaderTheme.OLED
    val accentColor = if (isDarkReader) Color(0xFF2DD4BF) else JoyReadPalette.PinePrimary

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(readerTheme.swatchColor)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                val native = keyEvent.nativeKeyEvent
                when (native.keyCode) {
                    KeyEvent.KEYCODE_VOLUME_DOWN -> {
                        if (native.action == KeyEvent.ACTION_DOWN) {
                            webViewRef?.evaluateJavascript("window.joyRead && window.joyRead.nextPage();", null)
                        }
                        true
                    }
                    KeyEvent.KEYCODE_VOLUME_UP -> {
                        if (native.action == KeyEvent.ACTION_DOWN) {
                            webViewRef?.evaluateJavascript("window.joyRead && window.joyRead.prevPage();", null)
                        }
                        true
                    }
                    else -> false
                }
            }
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): Boolean {
                            return true // 禁止外部 URL 跳转，锁定本地资产渲染
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            rendererReady = true
                            val safeCfi = JSONObject.quote(initialLocator)
                            view?.evaluateJavascript(
                                "window.joyRead && window.joyRead.loadBook($bookId, $safeCfi, null, 10);",
                                null
                            )
                            view?.evaluateJavascript(
                                "window.joyRead && window.joyRead.applyTheme('${readerTheme.bgHex}', '${readerTheme.fgHex}', $fontSizeSp, 1.85, $dyslexiaFriendly);",
                                null
                            )
                        }
                    }
                    addJavascriptInterface(
                        JoyReadBridge(
                            onProgressChanged = { loc, pct, ch ->
                                currentPct = pct
                                currentChapter = ch
                                onProgressPersist(loc, pct, ch)
                            },
                            onQuoteSelected = { quote, _ ->
                                selectedQuote = quote
                            },
                            onToggleChrome = {
                                showChrome = !showChrome
                                if (!showChrome) {
                                    showStyleSheet = false
                                }
                            }
                        ),
                        "JoyReadBridge"
                    )
                    loadUrl("file:///android_asset/epub-renderer/index.html")
                    webViewRef = this
                }
            },
            update = { webView ->
                if (rendererReady) {
                    webView.evaluateJavascript(
                        "window.joyRead && window.joyRead.applyTheme('${readerTheme.bgHex}', '${readerTheme.fgHex}', $fontSizeSp, 1.85, $dyslexiaFriendly);",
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

        // 顶部沉浸式自适应纸感导航栏
        AnimatedVisibility(
            visible = showChrome,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = readerTheme.chromeBg.copy(alpha = 0.96f),
                shadowElevation = 3.dp
            ) {
                Column(modifier = Modifier.statusBarsPadding()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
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
                                .padding(horizontal = 8.dp),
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
                                text = "第 $currentChapter 章 · 全书进度 ${"%.0f".format(currentPct)}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = readerTheme.chromeFg.copy(alpha = 0.68f)
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (bookmarkedCount > 0) {
                                JoyReadPalette.AmberSoft
                            } else {
                                readerTheme.chromeFg.copy(alpha = 0.08f)
                            },
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { bookmarkedCount += 1 }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_bookmark),
                                    contentDescription = "添加书签",
                                    tint = if (bookmarkedCount > 0) JoyReadPalette.AmberGold else readerTheme.chromeFg,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = if (bookmarkedCount > 0) "$bookmarkedCount" else "书签",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (bookmarkedCount > 0) JoyReadPalette.AmberInk else readerTheme.chromeFg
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
        }

        // 底部排版抽屉、听书迷你台与四联操控坞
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
                // 1. 排版与护眼主题色卡抽屉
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
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            // 4 套纸感色卡圆环选择器
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                AndroidReaderTheme.entries.forEach { themeItem ->
                                    val selected = readerTheme == themeItem
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(5.dp),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable { readerTheme = themeItem }
                                            .padding(horizontal = 6.dp, vertical = 4.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(34.dp)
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
                                                        .size(10.dp)
                                                        .clip(CircleShape)
                                                        .background(accentColor)
                                                )
                                            }
                                        }
                                        Text(
                                            text = themeItem.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (selected) accentColor else readerTheme.chromeFg.copy(alpha = 0.78f),
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                        )
                                    }
                                }
                            }

                            HorizontalDivider(color = readerTheme.chromeFg.copy(alpha = 0.08f))

                            // 字号无级步进器 + 无障碍宽字距 + 琥珀柔光滤镜
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { fontSizeSp = (fontSizeSp - 1).coerceAtLeast(13) },
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                    ) {
                                        Text("A-", color = readerTheme.chromeFg)
                                    }
                                    Text(
                                        text = "${fontSizeSp}sp",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = readerTheme.chromeFg
                                    )
                                    OutlinedButton(
                                        onClick = { fontSizeSp = (fontSizeSp + 1).coerceAtMost(28) },
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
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
                                        onClick = { dyslexiaFriendly = !dyslexiaFriendly }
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
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                // 2. TTS 语音听书迷你播放条
                if (showTtsBar) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = readerTheme.chromeBg),
                        elevation = CardDefaults.cardElevation(defaultElevation = 5.dp),
                        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.3f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_headphones),
                                    contentDescription = "听书",
                                    tint = accentColor,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "朗读中",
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
                                            1.0f -> 1.25f
                                            1.25f -> 1.5f
                                            1.5f -> 2.0f
                                            else -> 1.0f
                                        }
                                    }
                                )
                                ReaderToggleChip(
                                    label = "定时 ${ttsSleepMin}m",
                                    active = true,
                                    accentColor = accentColor,
                                    baseFg = readerTheme.chromeFg,
                                    onClick = {
                                        ttsSleepMin = when (ttsSleepMin) {
                                            15 -> 30
                                            30 -> 60
                                            else -> 15
                                        }
                                    }
                                )
                                ReaderToggleChip(
                                    label = "停止",
                                    active = false,
                                    accentColor = JoyReadPalette.RoseAlert,
                                    baseFg = JoyReadPalette.RoseAlert,
                                    onClick = { showTtsBar = false }
                                )
                            }
                        }
                    }
                }

                // 3. 底部主控工具坞
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = readerTheme.chromeBg.copy(alpha = 0.97f),
                    shadowElevation = 6.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ReaderDockItem(
                            iconRes = R.drawable.ic_palette,
                            label = "排版护眼",
                            active = showStyleSheet,
                            accentColor = accentColor,
                            fgColor = readerTheme.chromeFg,
                            onClick = { showStyleSheet = !showStyleSheet }
                        )

                        val mm = (pomodoroRemainingSec / 60).toString().padStart(2, '0')
                        val ss = (pomodoroRemainingSec % 60).toString().padStart(2, '0')
                        ReaderDockItem(
                            iconRes = R.drawable.ic_timer,
                            label = if (pomodoroRunning) "$mm:$ss" else "番茄专注",
                            active = pomodoroRunning,
                            accentColor = JoyReadPalette.AmberGold,
                            fgColor = readerTheme.chromeFg,
                            onClick = { pomodoroRunning = !pomodoroRunning }
                        )

                        ReaderDockItem(
                            iconRes = R.drawable.ic_headphones,
                            label = "语音听书",
                            active = showTtsBar,
                            accentColor = accentColor,
                            fgColor = readerTheme.chromeFg,
                            onClick = { showTtsBar = !showTtsBar }
                        )

                        Button(
                            onClick = {
                                selectedQuote = "第 $currentChapter 章核心脉络：离线优先存储、精准 CFI 锚点与防幻觉溯源检索"
                            },
                            shape = RoundedCornerShape(999.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = accentColor,
                                contentColor = if (isDarkReader) Color(0xFF042F2E) else Color.White
                            )
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_sparkles),
                                contentDescription = "AI 伴读",
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = " AI 伴读",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }
        }

        // 金句划词与 AI 伴读悬浮胶囊卡
        selectedQuote?.let { quote ->
            Card(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (showChrome) 82.dp else 24.dp, start = 14.dp, end = 14.dp)
                    .fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF0F1E2E)),
                elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "已摘录片段",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF5EEAD4)
                        )
                        Text(
                            text = "“$quote”",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Button(
                        onClick = { selectedQuote = null },
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 7.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF14B8A6),
                            contentColor = Color(0xFF042F2E)
                        )
                    ) {
                        Text("转存闪卡", style = MaterialTheme.typography.labelMedium)
                    }
                    IconButton(
                        onClick = { selectedQuote = null },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_close),
                            contentDescription = "关闭",
                            tint = Color.White.copy(alpha = 0.7f),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        // 45 分钟温情护眼提醒模态卡片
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
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 10.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = "温情护眼时刻",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                            )
                        }
                        Text(
                            text = "让双眼稍作远眺吧",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = "您已连续专注阅读 $eyeCareDelayMin 分钟。望向 6 米外的绿植或窗外放松 2 分钟，记忆吸收也会更稳固。",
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

        // 夜间琥珀柔光抗蓝光护眼浮层（不绑定 clickable，绝不拦截底层 WebView 触摸翻页与划词）
        if (warmFilterAlpha > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFFFFB74D).copy(alpha = warmFilterAlpha))
            )
        }
    }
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
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Icon(
            painter = painterResource(id = iconRes),
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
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
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
        )
    }
}
