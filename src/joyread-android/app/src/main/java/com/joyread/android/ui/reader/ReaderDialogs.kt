package com.joyread.android.ui.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.joyread.android.R
import com.joyread.android.data.local.LocalAnnotationEntity
import com.joyread.android.data.local.LocalBookChapterEntity
import com.joyread.android.data.local.LocalBookmarkEntity
import com.joyread.android.domain.focus.PomodoroTimerEngine
import com.joyread.android.domain.search.InBookSearcher
import com.joyread.android.ui.AiCompanionSessionUi
import com.joyread.android.ui.theme.JoyReadPalette
import kotlinx.coroutines.delay
import com.joyread.android.ui.theme.JoyReadDimens
import com.joyread.android.ui.theme.joyReadInputTextStyle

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
                    .padding(JoyReadDimens.dialogPadding),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("书摘高亮与知识沉淀", style = MaterialTheme.typography.titleLarge)
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(36.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(MaterialTheme.colorScheme.primary)
                        )
                        Text(
                            text = "“${quote.take(160)}”",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("高亮色：", style = MaterialTheme.typography.labelMedium)
                    colors.forEach { (hex, c) ->
                        val isSel = selectedColor == hex
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(c)
                                .border(
                                    width = if (isSel) 2.5.dp else 1.dp,
                                    color = if (isSel) JoyReadPalette.PinePrimary else Color.Gray.copy(alpha = 0.45f),
                                    shape = CircleShape
                                )
                                .clickable { selectedColor = hex },
                            contentAlignment = Alignment.Center
                        ) {
                            if (isSel) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(JoyReadPalette.PineDeep)
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = noteInput,
                    onValueChange = { noteInput = it },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    label = { Text("批注思考（支持 #标签 与 [[双链概念]]）") },
                    textStyle = joyReadInputTextStyle()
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(JoyReadDimens.buttonHeight),
                    shape = RoundedCornerShape(999.dp),
                    contentPadding = JoyReadDimens.buttonContentPadding
                ) {
                    Text("保存高亮与批注", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { onMakeQaCard(noteInput) },
                        modifier = Modifier
                            .weight(1f)
                            .height(JoyReadDimens.buttonHeight),
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = JoyReadDimens.buttonContentPadding
                    ) {
                        Text("转问答闪卡", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = onMakeClozeCard,
                        modifier = Modifier
                            .weight(1f)
                            .height(JoyReadDimens.buttonHeight),
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = JoyReadDimens.buttonContentPadding
                    ) {
                        Text("转挖空闪卡", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onAskAiExplain,
                        modifier = Modifier
                            .weight(1f)
                            .height(JoyReadDimens.buttonHeight),
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = JoyReadDimens.buttonContentPadding
                    ) {
                        Text("AI 深度精解", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = { onOpenQuoteImage(noteInput) },
                        modifier = Modifier
                            .weight(1f)
                            .height(JoyReadDimens.buttonHeight),
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = JoyReadDimens.buttonContentPadding
                    ) {
                        Text("生成金句图", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                modifier = Modifier.padding(JoyReadDimens.dialogPadding),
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
                                shape = RoundedCornerShape(14.dp),
                                color = if (isCurrent) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                },
                                border = if (isCurrent) {
                                    BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                                } else null,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectChapter(ch.chapterIndex) }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 11.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(3.dp)
                                            .height(18.dp)
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(
                                                if (isCurrent) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                                            )
                                    )
                                    Text(
                                        text = ch.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isCurrent) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = if (isCurrent) "当前 · ${ch.wordCount}字" else "${ch.wordCount}字",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal
                                    )
                                }
                            }
                        }

                        1 -> {
                            OutlinedButton(
                                onClick = onAddCurrentBookmark,
                                modifier = Modifier.fillMaxWidth().height(JoyReadDimens.buttonHeight),
                                shape = RoundedCornerShape(999.dp),
                                contentPadding = JoyReadDimens.buttonContentPadding
                            ) {
                                Text("+ 添加当前章节书签", maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                                            Text("移除", color = MaterialTheme.colorScheme.error, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }

                        else -> {
                            OutlinedButton(
                                onClick = onAddManualNote,
                                modifier = Modifier.fillMaxWidth().height(JoyReadDimens.buttonHeight),
                                shape = RoundedCornerShape(999.dp),
                                contentPadding = JoyReadDimens.buttonContentPadding
                            ) {
                                Text("+ 新建本章摘录批注", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (annotations.isEmpty()) {
                                Text(
                                    text = "暂无笔记。长按正文划选文字或点击上方按钮即可记录书摘与 #标签。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            annotations.forEach { anno ->
                                val noteAccent = parseHighlightColorOrDefault(
                                    anno.color,
                                    MaterialTheme.colorScheme.primary
                                )
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                    border = BorderStroke(0.75.dp, noteAccent.copy(alpha = 0.35f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(8.dp)
                                                    .clip(CircleShape)
                                                    .background(noteAccent)
                                            )
                                            Text(
                                                text = "第 ${anno.chapterIndex} 章",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                        if (anno.quoteText.isNotBlank()) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .width(3.dp)
                                                        .height(24.dp)
                                                        .clip(RoundedCornerShape(999.dp))
                                                        .background(noteAccent)
                                                )
                                                Text("“${anno.quoteText}”", style = MaterialTheme.typography.bodySmall)
                                            }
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
            // 全文检索会逐章读库，超长章节可能抛 SQLiteBlobTooBigException（CursorWindow 2MB）。
            // 这里是 Compose 的 LaunchedEffect，不受 ViewModel 的 crashGuard 保护，
            // 异常逃出去会直接闪退，必须就地兜底；CancellationException 是输入变化引起的正常取消，原样抛出。
            hits = try {
                if (onSearchFullBook != null) {
                    onSearchFullBook(q)
                } else {
                    val docs = chapters.map {
                        InBookSearcher.ChapterDoc(it.chapterIndex, it.title, it.startLocator, it.plainText)
                    }
                    InBookSearcher.search(docs, q)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                android.util.Log.e("JoyReadReader", "书内检索失败 q=$q", e)
                runCatching {
                    ReaderDiagnostics.record(
                        "SEARCH_FAIL",
                        mapOf("type" to e.javaClass.simpleName, "msg" to (e.message ?: "-"))
                    )
                }
                emptyList()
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
                modifier = Modifier.padding(JoyReadDimens.dialogPadding),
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
                    placeholder = { Text("输入关键词检索本书所有章节...") },
                    textStyle = joyReadInputTextStyle()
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
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = hit.title,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Surface(
                                            shape = RoundedCornerShape(999.dp),
                                            color = MaterialTheme.colorScheme.primaryContainer
                                        ) {
                                            Text(
                                                text = "命中 ${hit.matchCount} 处",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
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
                modifier = Modifier.padding(JoyReadDimens.dialogPadding),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("番茄心流专注计时", style = MaterialTheme.typography.titleLarge)
                Text(
                    text = "累计完成 3 次番茄专注即可点亮「专注达人」勋章",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val sweepProgress = (snapshot.progressPct / 100f).coerceIn(0f, 1f)
                val ringPrimary = if (snapshot.phase == PomodoroTimerEngine.Phase.FOCUS) {
                    JoyReadPalette.AmberGold
                } else {
                    MaterialTheme.colorScheme.primary
                }
                val ringTrack = MaterialTheme.colorScheme.surfaceVariant

                Box(
                    modifier = Modifier.size(148.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.size(144.dp)) {
                        val strokePx = 10.dp.toPx()
                        drawArc(
                            color = ringTrack,
                            startAngle = -90f,
                            sweepAngle = 360f,
                            useCenter = false,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round)
                        )
                        drawArc(
                            color = ringPrimary,
                            startAngle = -90f,
                            sweepAngle = (360f * (1f - sweepProgress)).coerceIn(8f, 360f),
                            useCenter = false,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round)
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = snapshot.formattedTime,
                            style = MaterialTheme.typography.headlineMedium,
                            color = ringPrimary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = when (snapshot.phase) {
                                PomodoroTimerEngine.Phase.FOCUS -> "心流专注中"
                                PomodoroTimerEngine.Phase.PAUSED -> "已暂停"
                                PomodoroTimerEngine.Phase.COMPLETED -> "已完成 ✓"
                                PomodoroTimerEngine.Phase.IDLE -> "准备就绪"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(15, 25, 45).forEach { mins ->
                        val active = snapshot.focusMinutes == mins
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .height(36.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { onSelectMinutes(mins) },
                            shape = RoundedCornerShape(999.dp),
                            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "${mins}分钟",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onReset,
                        modifier = Modifier
                            .weight(1f)
                            .height(JoyReadDimens.buttonHeight),
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = JoyReadDimens.buttonContentPadding
                    ) {
                        Text("重置", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Button(
                        onClick = {
                            if (snapshot.phase == PomodoroTimerEngine.Phase.FOCUS) onPause() else onStart()
                        },
                        modifier = Modifier
                            .weight(1.3f)
                            .height(JoyReadDimens.buttonHeight),
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = JoyReadDimens.buttonContentPadding
                    ) {
                        Text(
                            text = if (snapshot.phase == PomodoroTimerEngine.Phase.FOCUS) "暂停计时" else "开始专注",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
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
                    .padding(JoyReadDimens.dialogPadding),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("AI 章节语境伴读", style = MaterialTheme.typography.titleLarge)
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = "RAG 溯源",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }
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

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        "SUMMARY" to "本章精要",
                        "MINDMAP" to "结构提纲",
                        "EXPLAIN" to "核心精解"
                    ).forEach { (scene, label) ->
                        val active = session.sceneType == scene
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { onTriggerScene(scene, "") },
                            shape = RoundedCornerShape(999.dp),
                            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1
                                )
                            }
                        }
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
                        placeholder = { Text("基于本章内容提问...") },
                        textStyle = joyReadInputTextStyle()
                    )
                    Button(
                        onClick = {
                            if (customQuestion.isNotBlank()) {
                                onTriggerScene("QA", customQuestion)
                                customQuestion = ""
                            }
                        },
                        modifier = Modifier.height(56.dp),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp)
                    ) {
                        Text("提问", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                if (session.answer.isNotBlank() && !session.loading) {
                    OutlinedButton(
                        onClick = onSaveAsFlashcard,
                        modifier = Modifier.fillMaxWidth().height(JoyReadDimens.buttonHeight),
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = JoyReadDimens.buttonContentPadding
                    ) {
                        Text("一键将 AI 解析转存为 SM-2 记忆闪卡", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

private fun parseHighlightColorOrDefault(hex: String?, fallback: Color): Color {
    if (hex.isNullOrBlank()) return fallback
    return runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(fallback)
}

