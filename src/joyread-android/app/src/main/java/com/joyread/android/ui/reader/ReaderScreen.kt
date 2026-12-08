package com.joyread.android.ui.reader

import android.annotation.SuppressLint
import android.view.KeyEvent
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONObject
import kotlinx.coroutines.delay

enum class AndroidReaderTheme(val label: String, val bgHex: String, val fgHex: String) {
    PAPER("米白", "#FAF7F0", "#2C241E"),
    DAY("日间", "#FFFFFF", "#0F172A"),
    SEPIA("羊皮", "#F4EBD0", "#3B2F23"),
    OLED("OLED黑", "#000000", "#D1D5DB")
}

/**
 * Android 沉浸式混合阅读器界面（增强 UX-01 / UX-03 / FR-03-5）
 * - 支持硬件音量键翻页、WebView 左右滑动手势翻页；
 * - 支持 4 套护眼/OLED 纯黑主题、字号调节与阅读障碍友好宽字距；
 * - 内置 45 分钟护眼轻提醒（支持延迟 15 分钟）与 TTS 变速/定时控制条。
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
    var warmFilterAlpha by remember { mutableFloatStateOf(0f) } // 夜间柔光护眼暖色滤镜强度（0 / 0.12 / 0.22）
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

    Box(
        modifier = Modifier
            .fillMaxSize()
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
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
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

        // 顶部阅读进度条与工具栏
        if (showChrome) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter),
                tonalElevation = 4.dp
            ) {
                Column {
                    LinearProgressIndicator(
                        progress = { (currentPct / 100.0).toFloat().coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(onClick = onBack) { Text("返回") }
                        Text(text = bookTitle, style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(onClick = { bookmarkedCount += 1 }) { Text("★$bookmarkedCount") }
                            Text(text = "${"%.0f".format(currentPct)}%", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            // 底部控制区（含排版/主题抽屉与 TTS 听书条）
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter),
                tonalElevation = 4.dp
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (showStyleSheet) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            AndroidReaderTheme.entries.forEach { t ->
                                OutlinedButton(onClick = { readerTheme = t }) {
                                    Text(if (readerTheme == t) "✓${t.label}" else t.label)
                                }
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            OutlinedButton(onClick = { fontSizeSp = (fontSizeSp - 1).coerceAtLeast(13) }) { Text("A-") }
                            Text("字号 ${fontSizeSp}sp", modifier = Modifier.align(Alignment.CenterVertically))
                            OutlinedButton(onClick = { fontSizeSp = (fontSizeSp + 1).coerceAtMost(28) }) { Text("A+") }
                            OutlinedButton(onClick = { dyslexiaFriendly = !dyslexiaFriendly }) {
                                Text(if (dyslexiaFriendly) "宽字距:开" else "宽字距:关")
                            }
                            OutlinedButton(onClick = {
                                warmFilterAlpha = when {
                                    warmFilterAlpha < 0.05f -> 0.12f
                                    warmFilterAlpha < 0.18f -> 0.22f
                                    else -> 0f
                                }
                            }) {
                                Text(if (warmFilterAlpha > 0f) "柔光:${(warmFilterAlpha * 100).toInt()}%" else "柔光:关")
                            }
                        }
                    }

                    if (showTtsBar) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            OutlinedButton(onClick = {
                                ttsSpeed = when (ttsSpeed) {
                                    1.0f -> 1.25f
                                    1.25f -> 1.5f
                                    1.5f -> 2.0f
                                    else -> 1.0f
                                }
                            }) { Text("语速 ${ttsSpeed}x") }
                            OutlinedButton(onClick = {
                                ttsSleepMin = when (ttsSleepMin) {
                                    15 -> 30
                                    30 -> 60
                                    else -> 15
                                }
                            }) { Text("定时 ${ttsSleepMin}m") }
                            Button(onClick = { showTtsBar = false }) { Text("停止听书") }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        OutlinedButton(onClick = { showStyleSheet = !showStyleSheet }) { Text("主题/护眼") }
                        OutlinedButton(onClick = { pomodoroRunning = !pomodoroRunning }) {
                            val mm = (pomodoroRemainingSec / 60).toString().padStart(2, '0')
                            val ss = (pomodoroRemainingSec % 60).toString().padStart(2, '0')
                            Text(if (pomodoroRunning) "🍅$mm:$ss" else "番茄钟")
                        }
                        OutlinedButton(onClick = { showTtsBar = !showTtsBar }) { Text("听书") }
                        Button(onClick = { selectedQuote = "第 $currentChapter 章核心要点" }) { Text("AI伴读") }
                    }
                }
            }
        }

        if (eyeCarePromptVisible) {
            Surface(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp),
                tonalElevation = 6.dp
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("护眼轻提醒", style = MaterialTheme.typography.titleMedium)
                    Text("您已连续专注阅读 $eyeCareDelayMin 分钟，建议远眺放松双眼 2 分钟。")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            eyeCarePromptVisible = false
                            eyeCareDelayMin = 15
                            eyeCareCycleKey += 1
                        }) { Text("15分钟后提醒") }
                        Button(onClick = {
                            eyeCarePromptVisible = false
                            eyeCareDelayMin = 45
                            eyeCareCycleKey += 1
                        }) { Text("已休息继续") }
                    }
                }
            }
        }

        selectedQuote?.let { quote ->
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 84.dp, start = 16.dp, end = 16.dp)
                    .background(Color(0xFF1E293B))
                    .padding(12.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(text = "已选中：${quote.take(18)}...", color = Color.White)
                    OutlinedButton(onClick = { selectedQuote = null }) { Text("存入 SM-2 闪卡") }
                }
            }
        }
        // 夜间琥珀柔光抗蓝光护眼浮层（不拦截触摸事件）
        if (warmFilterAlpha > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFFFFB74D).copy(alpha = warmFilterAlpha))
            )
        }
    }
}
