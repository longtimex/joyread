package com.joyread.android.ui.review

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.joyread.android.R
import com.joyread.android.data.local.LocalReviewCardEntity
import com.joyread.android.domain.sm2.Sm2Scheduler
import com.joyread.android.ui.theme.JoyReadPalette

private data class Sm2ChoiceStyle(
    val quality: Int,
    val title: String,
    val hint: String,
    val accent: Color,
    val softBg: Color
)

/**
 * Android 离线 SM-2 闪卡复习界面（墨韵书香重构版：叠层卡片视觉、柔和解析揭晓与 2x2 语义色彩评分面板）
 */
@Composable
fun ReviewScreen(
    dueCards: List<LocalReviewCardEntity>,
    onCardRated: (LocalReviewCardEntity, Int, Sm2Scheduler.ScheduleResult) -> Unit
) {
    var ratedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var showAnswer by remember { mutableStateOf(false) }
    val remainingCards = remember(dueCards, ratedIds) {
        dueCards.filter { it.cardId !in ratedIds }
    }
    val completedCount = ratedIds.size
    val totalSessionCount = completedCount + remainingCards.size
    val safeTotal = totalSessionCount.coerceAtLeast(1)
    val progress = if (totalSessionCount == 0) {
        1f
    } else {
        (completedCount.toFloat() / safeTotal.toFloat()).coerceIn(0f, 1f)
    }

    val choices = remember {
        listOf(
            Sm2ChoiceStyle(1, "忘记", "重新记忆", JoyReadPalette.RoseAlert, JoyReadPalette.RoseSoft),
            Sm2ChoiceStyle(2, "困难", "印象模糊", JoyReadPalette.AmberGold, JoyReadPalette.AmberSoft),
            Sm2ChoiceStyle(3, "良好", "顺利回忆", JoyReadPalette.SkyInfo, JoyReadPalette.SkySoft),
            Sm2ChoiceStyle(4, "掌握", "脱口而出", JoyReadPalette.EmeraldOk, JoyReadPalette.EmeraldSoft)
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. 顶部记忆会话进度头
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "每日记忆复习",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "SM-2 间隔重复引擎 · 将划线批注转化为长期记忆",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = "$completedCount / $totalSessionCount",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
            }

            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(999.dp)),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                strokeCap = StrokeCap.Round
            )
        }

        val card = remainingCards.firstOrNull()
        if (card == null) {
            // 2A. 全部完成激励庆贺卡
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
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(58.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(
                                        JoyReadPalette.PinePrimary,
                                        JoyReadPalette.JadeBright
                                    )
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_sparkles),
                            contentDescription = "完成复习",
                            tint = Color.White,
                            modifier = Modifier.size(28.dp)
                        )
                    }

                    Text(
                        text = "今日记忆闪卡已全部达成！",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Text(
                        text = "本次共巩固 $completedCount 张核心知识闪卡，复习曲线参数已持久化至本地 Room 队列并将在联网时自动同步云端。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (dueCards.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        OutlinedButton(
                            onClick = {
                                ratedIds = emptySet()
                                showAnswer = false
                            },
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Text("再来一轮自测巩固")
                        }
                    }
                }
            }
        } else {
            // 2B. 叠层实体感知识闪卡容器
            Box(modifier = Modifier.fillMaxWidth()) {
                if (remainingCards.size > 1) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp)
                            .padding(top = 10.dp)
                            .height(220.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f))
                    )
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
                    elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // 卡片元数据顶栏
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.weight(1f, fill = false)
                            ) {
                                Text(
                                    text = "《${card.bookTitle}》",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }

                            Text(
                                text = "EF ${"%.2f".format(card.easinessFactor)} · 连胜 ${card.repetitions}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        // 正面思考提问区
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "思考线索 / 提问",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = card.frontPrompt,
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        // 背面答案揭晓区
                        if (!showAnswer) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(
                                onClick = { showAnswer = true },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                contentPadding = PaddingValues(vertical = 13.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                )
                            ) {
                                Text(
                                    text = "点击揭晓批注与核心答案",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }

                        AnimatedVisibility(
                            visible = showAnswer,
                            enter = fadeIn()
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "核心批注与解析",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.secondary,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = card.backAnswer,
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. 2x2 语义色彩 SM-2 记忆反馈评分矩阵（避免窄屏四列挤压换行）
            if (showAnswer) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "请评估本次回忆熟练度（系统将动态计算下次复习间隔）：",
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
                                    uiQuality = item.quality
                                )
                                Sm2RatingTile(
                                    style = item,
                                    nextIntervalDays = preview.intervalDays,
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        onCardRated(card, item.quality, preview)
                                        showAnswer = false
                                        ratedIds = ratedIds + card.cardId
                                    }
                                )
                            }
                        }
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
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable { onClick() },
        shape = RoundedCornerShape(18.dp),
        color = style.softBg.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, style.accent.copy(alpha = 0.35f))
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
                    color = Color(0xFF334155)
                )
            }

            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color.White.copy(alpha = 0.85f)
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
