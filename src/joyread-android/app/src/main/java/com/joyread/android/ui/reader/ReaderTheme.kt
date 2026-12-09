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

/** B2：阅读器主题枚举（从 ReaderScreen 拆出）。 */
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
