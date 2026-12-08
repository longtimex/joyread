package com.joyread.android.ui.review

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.joyread.android.data.local.LocalReviewCardEntity
import com.joyread.android.domain.sm2.Sm2Scheduler

/**
 * Android 离线 SM-2 闪卡复习界面（增强版：顶部会话进度条、四级间隔预览与完成激励总结）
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
    val totalCount = (completedCount + remainingCards.size).coerceAtLeast(1)
    val progress = (completedCount.toFloat() / totalCount.toFloat()).coerceIn(0f, 1f)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("每日记忆复习（SM-2）", style = MaterialTheme.typography.headlineSmall)
            Text("$completedCount / ${completedCount + remainingCards.size}", style = MaterialTheme.typography.labelLarge)
        }
        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())

        val card = remainingCards.firstOrNull()
        if (card == null) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("今日复习任务已全部完成！", style = MaterialTheme.typography.titleMedium)
                    Text("共完成 $completedCount 张知识闪卡复习，所有记录已安全写入 Room 本地队列并自动同步至云端。", style = MaterialTheme.typography.bodySmall)
                }
            }
        } else {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("来源：《${card.bookTitle}》 · EF=${card.easinessFactor} · 已复习 ${card.repetitions} 次", style = MaterialTheme.typography.labelMedium)
                    Text(card.frontPrompt, style = MaterialTheme.typography.titleMedium)
                    if (showAnswer) {
                        Text(card.backAnswer, style = MaterialTheme.typography.bodyMedium)
                    } else {
                        Button(onClick = { showAnswer = true }) { Text("显示批注与答案") }
                    }
                }
            }

            if (showAnswer) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    listOf(1 to "忘记", 2 to "困难", 3 to "良好", 4 to "掌握").forEach { (q, label) ->
                        val preview = Sm2Scheduler.calculateNext(card.easinessFactor, card.intervalDays, card.repetitions, q)
                        OutlinedButton(onClick = {
                            onCardRated(card, q, preview)
                            showAnswer = false
                            ratedIds = ratedIds + card.cardId
                        }) {
                            Text("$label(${preview.intervalDays}d)")
                        }
                    }
                }
            }
        }
    }
}
