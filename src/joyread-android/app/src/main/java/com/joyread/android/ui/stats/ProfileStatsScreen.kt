package com.joyread.android.ui.stats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Android 个人阅读统计、防焦虑护航、成就徽章与数据归档中心（增强 UX-05）
 */
@Composable
fun ProfileStatsScreen(
    streakDays: Int,
    freezeCards: Int,
    emaCpm: Int,
    pendingSyncCount: Int,
    onManualSync: () -> Unit
) {
    var dailyGoalMin by remember { mutableFloatStateOf(30f) }
    var archiveFeedback by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("阅读成就与云端同步", style = MaterialTheme.typography.headlineSmall)

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("本周温情阅读洞察", style = MaterialTheme.typography.labelMedium)
                Text("保持稳步阅读就是最好的积累，碎片时间打开前情回顾即可零阻力续读。", style = MaterialTheme.typography.bodySmall)
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("连续阅读", style = MaterialTheme.typography.labelMedium)
                    Text("$streakDays 天", style = MaterialTheme.typography.headlineMedium)
                }
                Column {
                    Text("连读冰冻卡", style = MaterialTheme.typography.labelMedium)
                    Text("$freezeCards 张", style = MaterialTheme.typography.headlineMedium)
                }
                Column {
                    Text("个人读速", style = MaterialTheme.typography.labelMedium)
                    Text("$emaCpm 字/分", style = MaterialTheme.typography.headlineMedium)
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("每日温柔阅读目标：${dailyGoalMin.toInt()} 分钟", style = MaterialTheme.typography.titleSmall)
                Slider(
                    value = dailyGoalMin,
                    onValueChange = { dailyGoalMin = it },
                    valueRange = 10f..120f,
                    steps = 21
                )
                Text("已解锁徽章：★ 书海启航 · ★ 专注达人", style = MaterialTheme.typography.bodySmall)
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("离线同步与个人数据主权", style = MaterialTheme.typography.titleMedium)
                Text("当前待冲刷本地变更：$pendingSyncCount 条（WorkManager 联网自动补传）", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onManualSync) { Text("立即同步") }
                    Button(onClick = { archiveFeedback = "已生成个人全量笔记与书单 ZIP 归档" }) { Text("导出个人 ZIP") }
                }
                archiveFeedback?.let { Text(it, style = MaterialTheme.typography.labelSmall) }
            }
        }
    }
}
