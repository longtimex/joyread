package com.joyread.android.ui.review

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.joyread.android.R
import com.joyread.android.data.local.LocalAnnotationEntity
import com.joyread.android.data.local.LocalBookEntity
import com.joyread.android.data.local.LocalReviewCardEntity
import com.joyread.android.domain.sm2.Sm2Scheduler
import com.joyread.android.ui.GraphEdgeUi
import com.joyread.android.ui.GraphNodeUi
import com.joyread.android.ui.JoyReadViewModel
import com.joyread.android.ui.QuoteSharePayload
import com.joyread.android.ui.theme.JoyReadPalette
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import com.joyread.android.ui.theme.JoyReadDimens
import com.joyread.android.ui.theme.joyReadInputTextStyle

private data class Sm2ChoiceStyle(
    val quality: Int,
    val title: String,
    val hint: String,
    val accent: Color,
    val lightBg: Color,
    val darkBg: Color
)

/**
 * Android 知识内化中心：SM-2 遗忘曲线闪卡（问答 QA + 挖空 CLOZE）+ 跨书笔记聚合 + 可交互知识星图（对应 FR-04 / 创新点三）
 */
@Composable
fun ReviewScreen(
    dueCards: List<LocalReviewCardEntity>,
    onCardRated: (LocalReviewCardEntity, Int, Sm2Scheduler.ScheduleResult) -> Unit,
    allCards: List<LocalReviewCardEntity> = dueCards,
    allAnnotations: List<LocalAnnotationEntity> = emptyList(),
    books: List<LocalBookEntity> = emptyList(),
    retentionRatePct: Double = 100.0,
    reviewedTotalCount: Int = 0,
    graphNodes: List<GraphNodeUi> = emptyList(),
    graphEdges: List<GraphEdgeUi> = emptyList(),
    onCreateCard: (bookId: Long, bookTitle: String, cardType: String, front: String, back: String) -> Unit = { _, _, _, _, _ -> },
    onDeleteCard: (Long) -> Unit = {},
    onDeleteAnnotation: (LocalAnnotationEntity) -> Unit = {},
    onShareQuote: (QuoteSharePayload) -> Unit = {},
    onExportMarkdownText: () -> String = { "" }
) {
    var subTab by remember { mutableIntStateOf(0) } // 0: 今日闪卡, 1: 笔记沉淀, 2: 知识星图
    var showCreateCardModal by remember { mutableStateOf(false) }
    var showDeckManagerModal by remember { mutableStateOf(false) }
    var markdownPreview by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. 顶部标题与新建闪卡按钮
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "知识内化与记忆复习",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    // 还没有任何自测记录时不显示「记忆保持率 100%」，避免新安装就出现一个虚高的指标
                    text = if (reviewedTotalCount == 0) {
                        "暂无自测记录 · 完成第一次闪卡复习后开始统计记忆保持率"
                    } else {
                        "记忆保持率 ${"%.1f".format(retentionRatePct)}% · 累计自测 $reviewedTotalCount 次"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            OutlinedButton(
                onClick = { showCreateCardModal = true },
                shape = RoundedCornerShape(999.dp),
                contentPadding = JoyReadDimens.buttonContentPaddingCompact,
                modifier = Modifier.height(JoyReadDimens.buttonHeightCompact)
            ) {
                Text("+ 制闪卡", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }

        // 2. 三维子视图统一分段胶囊切换：今日闪卡 | 笔记库 | 知识星图
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
            border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf(
                    0 to "闪卡 (${dueCards.size})",
                    1 to "笔记 (${allAnnotations.size})",
                    2 to "星图 (${graphNodes.size})"
                ).forEach { (idx, title) ->
                    val selected = subTab == idx
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable { subTab = idx },
                        shape = RoundedCornerShape(999.dp),
                        color = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
                        shadowElevation = if (selected) 1.5.dp else 0.dp
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        when (subTab) {
            0 -> Sm2FlashcardDeckSection(
                dueCards = dueCards,
                totalDeckSize = allCards.size,
                onCardRated = onCardRated,
                onOpenDeckManager = { showDeckManagerModal = true },
                onOpenCreateCard = { showCreateCardModal = true }
            )

            1 -> NotesAggregationSection(
                annotations = allAnnotations,
                books = books,
                onShareQuote = onShareQuote,
                onConvertToCard = { anno, bookTitle ->
                    val front = anno.noteContent.ifBlank { "回顾《$bookTitle》第 ${anno.chapterIndex} 章核心摘录：" }
                    val back = anno.quoteText.ifBlank { anno.noteContent }
                    onCreateCard(anno.bookId, bookTitle, "QA", front, back)
                },
                onDeleteAnnotation = onDeleteAnnotation,
                onOpenMarkdownExport = { markdownPreview = onExportMarkdownText() }
            )

            else -> KnowledgeStarGraphSection(
                nodes = graphNodes,
                edges = graphEdges
            )
        }
    }

    if (showCreateCardModal) {
        CreateFlashcardModal(
            books = books,
            onSubmit = { bId, bTitle, type, front, back ->
                onCreateCard(bId, bTitle, type, front, back)
                showCreateCardModal = false
            },
            onDismiss = { showCreateCardModal = false }
        )
    }

    if (showDeckManagerModal) {
        DeckManagerModal(
            allCards = allCards,
            onDeleteCard = onDeleteCard,
            onDismiss = { showDeckManagerModal = false }
        )
    }

    markdownPreview?.let { md ->
        MarkdownExportDialog(
            markdown = md,
            onDismiss = { markdownPreview = null }
        )
    }
}

@Composable
private fun Sm2FlashcardDeckSection(
    dueCards: List<LocalReviewCardEntity>,
    totalDeckSize: Int,
    onCardRated: (LocalReviewCardEntity, Int, Sm2Scheduler.ScheduleResult) -> Unit,
    onOpenDeckManager: () -> Unit,
    onOpenCreateCard: () -> Unit
) {
    var sessionCompletedInTurn by remember { mutableIntStateOf(0) }
    var showAnswer by remember { mutableStateOf(false) }
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current

    val totalSession = (sessionCompletedInTurn + dueCards.size).coerceAtLeast(1)
    val progress = if (dueCards.isEmpty()) 1f else (sessionCompletedInTurn.toFloat() / totalSession.toFloat()).coerceIn(0f, 1f)

    val choices = remember {
        listOf(
            Sm2ChoiceStyle(1, "忘记", "重新记忆", JoyReadPalette.RoseAlert, JoyReadPalette.RoseSoft, JoyReadPalette.RoseDarkSoft),
            Sm2ChoiceStyle(2, "困难", "印象模糊", JoyReadPalette.AmberGold, JoyReadPalette.AmberSoft, JoyReadPalette.AmberDarkSoft),
            Sm2ChoiceStyle(3, "良好", "顺利回忆", JoyReadPalette.SkyInfo, JoyReadPalette.SkySoft, JoyReadPalette.SkyDarkSoft),
            Sm2ChoiceStyle(4, "掌握", "脱口而出", JoyReadPalette.EmeraldOk, JoyReadPalette.EmeraldSoft, JoyReadPalette.EmeraldDarkSoft)
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "今日待复习进度：$sessionCompletedInTurn / ${sessionCompletedInTurn + dueCards.size}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = "管理全部卡片 ($totalDeckSize)",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.clickable { onOpenDeckManager() }
        )
    }

    val animatedDeckProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = tween(durationMillis = 360),
        label = "sm2DeckProgress"
    )

    LinearProgressIndicator(
        progress = { animatedDeckProgress },
        modifier = Modifier
            .fillMaxWidth()
            .height(7.dp)
            .clip(RoundedCornerShape(999.dp)),
        color = MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.surfaceVariant,
        strokeCap = StrokeCap.Round
    )

    val card = dueCards.firstOrNull()
    if (card == null) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(26.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                listOf(JoyReadPalette.PinePrimary, JoyReadPalette.JadeBright)
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_sparkles),
                        contentDescription = "完成",
                        tint = Color.White,
                        modifier = Modifier.size(26.dp)
                    )
                }
                Text("今日待复习队列已全部清零！", style = MaterialTheme.typography.titleLarge)
                Text(
                    text = "卡片已按 SM-2 间隔重复周期排入未来复习日程。您可以在阅读时长按划选金句或点击下方按钮随时新增问答/挖空闪卡。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                    onClick = onOpenCreateCard,
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.height(JoyReadDimens.buttonHeightCompact),
                    contentPadding = JoyReadDimens.buttonContentPaddingCompact
                ) {
                    Text("+ 手动新建问答 / 挖空闪卡", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    } else {
        val isCloze = card.cardType.equals("CLOZE", ignoreCase = true) || card.frontPrompt.contains("{{")
        val renderedPrompt = remember(card.frontPrompt, showAnswer, isCloze) {
            if (isCloze) formatClozeText(card.frontPrompt, revealed = showAnswer) else card.frontPrompt
        }
        val flipPulse by animateFloatAsState(
            targetValue = if (showAnswer) 1f else 0.992f,
            animationSpec = spring(dampingRatio = 0.68f, stiffness = 420f),
            label = "flashcardScale"
        )
        val isDark = isSystemInDarkTheme()

        Box(modifier = Modifier.fillMaxWidth()) {
            if (dueCards.size > 2) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp)
                        .padding(top = 18.dp)
                        .height(198.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                )
            }
            if (dueCards.size > 1) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp)
                        .padding(top = 10.dp)
                        .height(210.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f))
                )
            }

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        scaleX = flipPulse
                        scaleY = flipPulse
                    },
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(
                    width = if (showAnswer) 1.dp else 0.75.dp,
                    color = if (showAnswer) MaterialTheme.colorScheme.primary.copy(alpha = 0.4f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
            ) {
                Column(
                    modifier = Modifier.padding(JoyReadDimens.cardPadding),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (isCloze) {
                                    if (isDark) JoyReadPalette.AmberDarkSoft else JoyReadPalette.AmberSoft
                                } else {
                                    MaterialTheme.colorScheme.primaryContainer
                                }
                            ) {
                                Text(
                                    text = if (isCloze) "挖空卡" else "问答卡",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isCloze) {
                                        if (isDark) Color(0xFFFCD34D) else JoyReadPalette.AmberInk
                                    } else {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    },
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                )
                            }
                            Text(
                                text = "《${card.bookTitle}》",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                        ) {
                            Text(
                                text = "EF ${"%.2f".format(card.easinessFactor)} · 连胜 ${card.repetitions}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = if (isCloze) "请在脑海中补全空白处概念：" else "主动回忆线索：",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = renderedPrompt,
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    if (!showAnswer) {
                        Button(
                            onClick = { showAnswer = true },
                            modifier = Modifier.fillMaxWidth().height(JoyReadDimens.buttonHeight),
                            shape = JoyReadDimens.shapeChip,
                            contentPadding = JoyReadDimens.buttonContentPadding
                        ) {
                            Text("翻转揭晓答案与原书批注", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    AnimatedVisibility(
                        visible = showAnswer,
                        enter = expandVertically(tween(220)) + fadeIn(tween(200)),
                        exit = shrinkVertically(tween(160)) + fadeOut(tween(140))
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "参考解析 / 原书批注",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.secondary,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(card.backAnswer, style = MaterialTheme.typography.bodyLarge)
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showAnswer) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "按回忆难易度自评（立即落盘 Room 并计算下次复习日期）：",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                choices.chunked(2).forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        rowItems.forEach { item ->
                            val preview = Sm2Scheduler.calculateNext(
                                currentEf = card.easinessFactor,
                                currentIntervalDays = card.intervalDays,
                                currentRepetitions = card.repetitions,
                                // 这里是 Compose 渲染路径，抛异常会崩掉整个复习页；
                                // calculateNext 对越界值 require 抛错，所以在传入前先钳位
                                uiQuality = item.quality.coerceIn(1, 4)
                            )
                            Sm2RatingTile(
                                style = item,
                                nextIntervalDays = preview.intervalDays,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    // D6：评分是高频操作，给一次轻触反馈确认「这一下算数了」
                                    runCatching {
                                        haptic.performHapticFeedback(
                                            androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress
                                        )
                                    }
                                    onCardRated(card, item.quality, preview)
                                    showAnswer = false
                                    sessionCompletedInTurn += 1
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 将 {{关键词}} 挖空语法转换为未揭晓时的 [ ＿＿＿ ] 或揭晓后的 【关键词】
 */
fun formatClozeText(raw: String, revealed: Boolean): String {
    return raw.replace(Regex("\\{\\{([^}]+)}}")) { match ->
        if (revealed) "【${match.groupValues[1]}】" else "[ ＿＿＿ ]"
    }
}

@Composable
private fun NotesAggregationSection(
    annotations: List<LocalAnnotationEntity>,
    books: List<LocalBookEntity>,
    onShareQuote: (QuoteSharePayload) -> Unit,
    onConvertToCard: (LocalAnnotationEntity, String) -> Unit,
    onDeleteAnnotation: (LocalAnnotationEntity) -> Unit,
    onOpenMarkdownExport: () -> Unit
) {
    val booksMap = remember(books) { books.associateBy { it.bookId } }
    val allTags = remember(annotations) {
        annotations.flatMap { JoyReadViewModel.extractHashTags(it.noteContent) }.distinct()
    }
    var selectedTag by remember { mutableStateOf<String?>(null) }

    val filtered = remember(annotations, selectedTag) {
        if (selectedTag == null) annotations
        else annotations.filter { it.noteContent.contains("#$selectedTag") }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "跨书划线与批注 (${filtered.size})",
            style = MaterialTheme.typography.titleMedium
        )
        OutlinedButton(
            onClick = onOpenMarkdownExport,
            shape = RoundedCornerShape(999.dp),
            contentPadding = JoyReadDimens.buttonContentPaddingCompact,
            modifier = Modifier.height(JoyReadDimens.buttonHeightCompact)
        ) {
            Text("导出 Markdown", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }

    if (allTags.isNotEmpty()) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                FilterChip(
                    selected = selectedTag == null,
                    onClick = { selectedTag = null },
                    label = { Text("全部标签") }
                )
            }
            items(allTags) { tag ->
                FilterChip(
                    selected = selectedTag == tag,
                    onClick = { selectedTag = if (selectedTag == tag) null else tag },
                    label = { Text("#$tag") }
                )
            }
        }
    }

    if (filtered.isEmpty()) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
        ) {
            Column(
                modifier = Modifier.padding(JoyReadDimens.cardPadding),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("暂无划线批注记录", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "下载首装无预置虚假笔记。打开任意书籍长按划选正文或点击「目录/笔记 → 新建摘录」，即可在此按 #标签 聚合并一键生成金句图。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    } else {
        filtered.forEach { anno ->
            val book = booksMap[anno.bookId]
            val bookTitle = book?.title ?: "藏书 #${anno.bookId}"
            val highlightTint = remember(anno.color) {
                runCatching { Color(android.graphics.Color.parseColor(anno.color)) }
                    .getOrDefault(JoyReadPalette.PinePrimary)
            }
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(
                    modifier = Modifier.padding(JoyReadDimens.cardPadding),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(highlightTint)
                        )
                        Text(
                            text = "《$bookTitle》 · 第 ${anno.chapterIndex} 章",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (anno.quoteText.isNotBlank()) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(28.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(highlightTint)
                            )
                            Text(
                                text = "“${anno.quoteText}”",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    if (anno.noteContent.isNotBlank()) {
                        Text(
                            text = "批注：${anno.noteContent}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .height(32.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { onConvertToCard(anno, bookTitle) },
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "转存闪卡",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            }
                        }
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .height(32.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .clickable {
                                    onShareQuote(
                                        QuoteSharePayload(
                                            quoteText = anno.quoteText.ifBlank { anno.noteContent },
                                            noteText = anno.noteContent,
                                            bookTitle = bookTitle,
                                            author = book?.author.orEmpty()
                                        )
                                    )
                                },
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "金句卡片",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            }
                        }
                        Surface(
                            modifier = Modifier
                                .weight(0.72f)
                                .height(32.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { onDeleteAnnotation(anno) },
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "删除",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 可交互跨书知识星图（解析 #标签 与 [[双链概念]]，基于环形力导向图布局支持节点点选探查）
 */
@Composable
private fun KnowledgeStarGraphSection(
    nodes: List<GraphNodeUi>,
    edges: List<GraphEdgeUi>
) {
    var selectedNode by remember(nodes) { mutableStateOf(nodes.firstOrNull()) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f))
    ) {
        Column(
            modifier = Modifier.padding(JoyReadDimens.cardPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("跨书个人知识星图", style = MaterialTheme.typography.titleMedium)
            if (nodes.isEmpty()) {
                Text(
                    text = "当前知识星图为空（0 节点）。在阅读器中添加带有 #标签 或 [[双链概念]] 的批注后，系统将自动连接书籍、书摘、标签与跨书概念形成星图。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    listOf(
                        "书目" to JoyReadPalette.PinePrimary,
                        "批注" to JoyReadPalette.AmberGold,
                        "#标签" to JoyReadPalette.SkyInfo,
                        "[[双链]]" to Color(0xFF7C3AED)
                    ).forEach { (name, color) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(color)
                            )
                            Text(name, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }

                var nodeCenters by remember { mutableStateOf<Map<String, Offset>>(emptyMap()) }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(276.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(
                            Brush.radialGradient(
                                colors = listOf(Color(0xFF13253A), Color(0xFF09121F))
                            )
                        )
                        .pointerInput(nodes) {
                            detectTapGestures { tapOffset ->
                                val hit = nodes.minByOrNull { n ->
                                    val c = nodeCenters[n.id] ?: Offset.Zero
                                    hypot(tapOffset.x - c.x, tapOffset.y - c.y)
                                }
                                if (hit != null) {
                                    val c = nodeCenters[hit.id] ?: Offset.Zero
                                    if (hypot(tapOffset.x - c.x, tapOffset.y - c.y) <= 68f) {
                                        selectedNode = hit
                                    }
                                }
                            }
                        }
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val radiusOuter = minOf(cx, cy) * 0.74f
                        val radiusInner = radiusOuter * 0.45f

                        // 星轨同心参考环
                        drawCircle(
                            color = Color(0xFF5EEAD4).copy(alpha = 0.08f),
                            radius = radiusInner,
                            center = Offset(cx, cy),
                            style = Stroke(width = 1.2f)
                        )
                        drawCircle(
                            color = Color(0xFF94A3B8).copy(alpha = 0.1f),
                            radius = radiusOuter,
                            center = Offset(cx, cy),
                            style = Stroke(width = 1.2f)
                        )

                        val positions = LinkedHashMap<String, Offset>()
                        val bookAndTags = nodes.filter { it.category == "BOOK" || it.category == "TAG" || it.category == "CONCEPT" }
                        val noteNodes = nodes.filter { it.category == "NOTE" }

                        bookAndTags.forEachIndexed { idx, n ->
                            val angle = (2.0 * PI * idx) / bookAndTags.size.coerceAtLeast(1)
                            positions[n.id] = Offset(
                                (cx + radiusInner * cos(angle)).toFloat(),
                                (cy + radiusInner * sin(angle)).toFloat()
                            )
                        }
                        noteNodes.forEachIndexed { idx, n ->
                            val angle = (2.0 * PI * idx) / noteNodes.size.coerceAtLeast(1) + 0.35
                            positions[n.id] = Offset(
                                (cx + radiusOuter * cos(angle)).toFloat(),
                                (cy + radiusOuter * sin(angle)).toFloat()
                            )
                        }
                        nodeCenters = positions

                        val selId = selectedNode?.id
                        val connectedIds = buildSet {
                            if (selId != null) {
                                add(selId)
                                edges.forEach { e ->
                                    if (e.sourceId == selId) add(e.targetId)
                                    if (e.targetId == selId) add(e.sourceId)
                                }
                            }
                        }

                        // 绘制关联边（当前选中节点的关联边高亮发光）
                        for (e in edges) {
                            val p1 = positions[e.sourceId] ?: continue
                            val p2 = positions[e.targetId] ?: continue
                            val highlighted = selId != null && (e.sourceId == selId || e.targetId == selId)
                            drawLine(
                                color = if (highlighted) Color(0xFF5EEAD4).copy(alpha = 0.85f) else Color(0xFF5EEAD4).copy(alpha = 0.22f),
                                start = p1,
                                end = p2,
                                strokeWidth = if (highlighted) 3.4f else 1.8f,
                                cap = StrokeCap.Round
                            )
                        }

                        // 绘制节点星点与外圈光晕
                        for (n in nodes) {
                            val center = positions[n.id] ?: continue
                            val color = when (n.category) {
                                "BOOK" -> Color(0xFF14B8A6)
                                "NOTE" -> Color(0xFFFBBF24)
                                "TAG" -> Color(0xFF38BDF8)
                                else -> Color(0xFFA78BFA)
                            }
                            val isSel = selId == n.id
                            val isLinked = n.id in connectedIds
                            if (isSel) {
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        colors = listOf(color.copy(alpha = 0.45f), Color.Transparent),
                                        center = center,
                                        radius = 34f
                                    ),
                                    radius = 34f,
                                    center = center
                                )
                                drawCircle(
                                    color = Color.White.copy(alpha = 0.85f),
                                    radius = if (n.category == "BOOK") 19f else 15f,
                                    center = center,
                                    style = Stroke(width = 2.2f)
                                )
                            } else if (isLinked) {
                                drawCircle(
                                    color = color.copy(alpha = 0.22f),
                                    radius = 20f,
                                    center = center
                                )
                            }
                            drawCircle(
                                color = if (isLinked || selId == null) color else color.copy(alpha = 0.48f),
                                radius = if (n.category == "BOOK") 15f else 11f,
                                center = center
                            )
                            drawCircle(
                                color = Color.White.copy(alpha = 0.5f),
                                radius = 3.2f,
                                center = Offset(center.x - 3f, center.y - 3f)
                            )
                        }
                    }
                }

                // 节点快速定位胶囊条
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(nodes.take(12), key = { it.id }) { node ->
                        val isSel = selectedNode?.id == node.id
                        FilterChip(
                            selected = isSel,
                            onClick = { selectedNode = node },
                            shape = RoundedCornerShape(999.dp),
                            label = {
                                Text(
                                    text = node.label.take(10),
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        )
                    }
                }

                selectedNode?.let { sel ->
                    val connectedCount = edges.count { it.sourceId == sel.id || it.targetId == sel.id }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "当前选中节点：【${sel.label}】（类型：${sel.category} · 关联连接 $connectedCount 条，点击画布星点可切换）",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CreateFlashcardModal(
    books: List<LocalBookEntity>,
    onSubmit: (bookId: Long, bookTitle: String, cardType: String, front: String, back: String) -> Unit,
    onDismiss: () -> Unit
) {
    var cardType by remember { mutableStateOf("QA") }
    var selectedBook by remember { mutableStateOf(books.firstOrNull()) }
    var front by remember { mutableStateOf("") }
    var back by remember { mutableStateOf("") }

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
                Text("新建 SM-2 记忆闪卡", style = MaterialTheme.typography.titleLarge)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("QA" to "问答卡 (QA)", "CLOZE" to "挖空卡 ({{...}})").forEach { (typeCode, label) ->
                        val active = cardType == typeCode
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .height(36.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { cardType = typeCode },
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

                if (books.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(books) { b ->
                            FilterChip(
                                selected = selectedBook?.bookId == b.bookId,
                                onClick = { selectedBook = b },
                                label = { Text(b.title.take(10), style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = front,
                    onValueChange = { front = it },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    label = {
                        Text(if (cardType == "CLOZE") "挖空句子（用 {{关键词}} 标记挖空词）" else "正面提问")
                    },
                    textStyle = joyReadInputTextStyle()
                )
                OutlinedTextField(
                    value = back,
                    onValueChange = { back = it },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    label = { Text("背面答案与批注解析") },
                    textStyle = joyReadInputTextStyle()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(1f)
                            .height(JoyReadDimens.buttonHeight),
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = JoyReadDimens.buttonContentPadding
                    ) {
                        Text("取消", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Button(
                        onClick = {
                            onSubmit(
                                selectedBook?.bookId ?: 0L,
                                selectedBook?.title ?: "随身闪卡",
                                cardType,
                                front,
                                back
                            )
                        },
                        modifier = Modifier
                            .weight(1.35f)
                            .height(JoyReadDimens.buttonHeight),
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = JoyReadDimens.buttonContentPadding
                    ) {
                        Text("加入复习队列", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun DeckManagerModal(
    allCards: List<LocalReviewCardEntity>,
    onDeleteCard: (Long) -> Unit,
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
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("全部闪卡库 (${allCards.size})", style = MaterialTheme.typography.titleLarge)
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
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    allCards.forEach { c ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "[${c.cardType}] 《${c.bookTitle}》 · 间隔 ${c.intervalDays}d",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(c.frontPrompt, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                                }
                                TextButton(onClick = { onDeleteCard(c.cardId) }) {
                                    Text("删除", color = MaterialTheme.colorScheme.error, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
private fun MarkdownExportDialog(
    markdown: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }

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
                Text("Markdown 读书笔记导出", style = MaterialTheme.typography.titleLarge)
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp)
                    ) {
                        Text(markdown, style = MaterialTheme.typography.bodySmall)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(1f)
                            .height(JoyReadDimens.buttonHeight),
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = JoyReadDimens.buttonContentPadding
                    ) {
                        Text("关闭", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Button(
                        onClick = {
                            // 剪贴板走 Binder，单次事务上限约 1MB；笔记很多时整段 setPrimaryClip
                            // 会抛 TransactionTooLargeException，在主线程点击回调里就是直接闪退。
                            if (markdown.length > MAX_CLIPBOARD_CHARS) {
                                android.widget.Toast.makeText(
                                    context,
                                    "笔记内容过多，无法整段复制，请改用个人页的导出归档功能",
                                    android.widget.Toast.LENGTH_LONG
                                ).show()
                            } else {
                                val ok = runCatching {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.setPrimaryClip(ClipData.newPlainText("JoyRead Markdown", markdown))
                                    cm != null
                                }.getOrDefault(false)
                                if (ok) {
                                    copied = true
                                } else {
                                    android.widget.Toast.makeText(
                                        context,
                                        "复制失败，请改用个人页的导出归档功能",
                                        android.widget.Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        },
                        modifier = Modifier
                            .weight(1.4f)
                            .height(JoyReadDimens.buttonHeight),
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = JoyReadDimens.buttonContentPadding
                    ) {
                        Text(if (copied) "已复制 ✓" else "复制 Markdown", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun Sm2RatingTile(
    style: Sm2ChoiceStyle,
    nextIntervalDays: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val isDark = isSystemInDarkTheme()
    val containerColor = if (isDark) style.darkBg else style.lightBg.copy(alpha = 0.78f)
    val hintColor = if (isDark) MaterialTheme.colorScheme.onSurfaceVariant else Color(0xFF334155)
    val badgeBg = if (isDark) Color.Black.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.9f)

    Surface(
        modifier = modifier
            .height(66.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable { onClick() },
        shape = RoundedCornerShape(18.dp),
        color = containerColor,
        border = BorderStroke(1.dp, style.accent.copy(alpha = if (isDark) 0.5f else 0.35f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = style.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = style.accent,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = style.hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = hintColor
                )
            }

            Surface(
                shape = RoundedCornerShape(999.dp),
                color = badgeBg
            ) {
                Text(
                    text = "${nextIntervalDays}天后",
                    style = MaterialTheme.typography.labelMedium,
                    color = style.accent,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                )
            }
        }
    }
}

/** 剪贴板单次复制上限（UTF-16 约 200KB），远低于 Binder 1MB 事务上限，留足余量。 */
private const val MAX_CLIPBOARD_CHARS = 100_000
