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

/** B2：阅读器各类弹窗（批注、目录/书签/笔记、书内检索、番茄钟、AI 伴读）。 */
@Composable
internal fun QuoteAnnotationActionDialog(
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
internal fun TocBookmarksNotesDialog(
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
internal fun InBookSearchModal(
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
internal fun PomodoroControlModal(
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
internal fun AiCompanionModal(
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

