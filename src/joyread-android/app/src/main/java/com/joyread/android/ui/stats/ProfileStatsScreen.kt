package com.joyread.android.ui.stats

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.joyread.android.BuildConfig
import com.joyread.android.R
import com.joyread.android.data.local.LocalBadgeEntity
import com.joyread.android.data.local.LocalDailyStatEntity
import com.joyread.android.data.remote.UserDeviceDto
import com.joyread.android.ui.compliance.LegalDocumentDialog
import com.joyread.android.ui.theme.JoyReadDimens
import com.joyread.android.ui.theme.JoyReadPalette
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import com.joyread.android.ui.theme.joyReadInputTextStyle

/**
 * Android 个人阅读数据看板、防焦虑连胜保护、书摘金句工坊、云端设备治理与应用商店隐私合规中心
 *
 * 严格遵循真实数据原则：
 * - 首次下载安装后：今日阅读 0 分钟、连续阅读 0 天、累计阅读 0 字、7 日柱状图与 28 天热力图全空白（0）、勋章 0/6 已点亮；
 * - 所有图表与勋章完全由用户在阅读器中的真实阅读心跳、番茄钟、笔记与闪卡复习行为动态驱动。
 */
@Composable
fun ProfileStatsScreen(
    streakDays: Int,
    freezeCards: Int,
    emaCpm: Int,
    readingSpeedMeasured: Boolean = true,
    pendingSyncCount: Int,
    onManualSync: () -> Unit,
    /** BUG-01：被服务端拒绝、重试超限的改动数量，需要明确告知用户而不是静默丢弃 */
    deadSyncCount: Int = 0,
    onRetryDeadSync: () -> Unit = {},
    todayDurationSeconds: Int = 0,
    totalDurationSeconds: Int = 0,
    totalWordsRead: Int = 0,
    dailyGoalMin: Int = 30,
    onUpdateDailyGoal: (Int) -> Unit = {},
    dailyStats: List<LocalDailyStatEntity> = emptyList(),
    badges: List<LocalBadgeEntity> = emptyList(),
    onUseFreezeCard: () -> Unit = {},
    onExportZipArchive: () -> Unit = {},
    /** A3：导出阅读器诊断日志，用于排查白屏/降级 */
    onExportDiagnostics: () -> Unit = {},
    /** D10：意见反馈（邮件），附带机型与版本信息 */
    onSendFeedback: () -> Unit = {},
    onOpenQuoteWorkshop: () -> Unit = {},
    isLoggedIn: Boolean = false,
    userNickname: String = "本地书友",
    userEmail: String = "",
    serverBaseUrl: String = "",
    onlineDevices: List<UserDeviceDto> = emptyList(),
    onOpenAuth: () -> Unit = {},
    onLogout: () -> Unit = {},
    onRefreshDevices: () -> Unit = {},
    onRevokeDevice: (Long) -> Unit = {},
    onUpdateServerUrl: (String) -> Unit = {},
    onResetAllData: () -> Unit = {}
) {
    var goalSlider by remember(dailyGoalMin) { mutableFloatStateOf(dailyGoalMin.toFloat()) }
    var showServerDialog by remember { mutableStateOf(false) }
    var showDevicesDialog by remember { mutableStateOf(false) }
    var showResetConfirmDialog by remember { mutableStateOf(false) }
    var legalDialogTab by remember { mutableStateOf<Int?>(null) }

    val statsMap = remember(dailyStats) { dailyStats.associateBy { it.date } }
    val todayMinutes = todayDurationSeconds / 60
    val totalMinutes = totalDurationSeconds / 60
    val todayGoalProgress = (todayDurationSeconds.toFloat() / (dailyGoalMin.coerceAtLeast(1) * 60f)).coerceIn(0f, 1f)
    val animatedTodayProgress by animateFloatAsState(
        targetValue = todayGoalProgress,
        animationSpec = tween(durationMillis = 520),
        label = "todayGoalArc"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. 书斋名片、今日目标圆环与云端账号入口
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(6.dp, RoundedCornerShape(24.dp), ambientColor = JoyReadPalette.PineDeep)
                .clip(RoundedCornerShape(24.dp))
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            Color(0xFF063234),
                            JoyReadPalette.PinePrimary,
                            Color(0xFF13887D)
                        )
                    )
                )
        ) {
            Canvas(modifier = Modifier.matchParentSize()) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFFFBBF24).copy(alpha = 0.16f), Color.Transparent),
                        center = Offset(size.width * 0.9f, size.height * 0.15f),
                        radius = size.width * 0.48f
                    ),
                    radius = size.width * 0.48f,
                    center = Offset(size.width * 0.9f, size.height * 0.15f)
                )
            }
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.18f))
                                .border(1.dp, Color(0xFFFEF3C7).copy(alpha = 0.45f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = userNickname.firstOrNull()?.toString() ?: "悦",
                                style = MaterialTheme.typography.headlineSmall,
                                color = Color(0xFFFEF3C7),
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Column {
                            Text(
                                text = userNickname,
                                style = MaterialTheme.typography.titleLarge,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (isLoggedIn) "$userEmail · 云端同步已开启" else "离线本地模式 · 登录可跨端同步",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFCCFBF1),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Button(
                        onClick = { if (isLoggedIn) onLogout() else onOpenAuth() },
                        shape = JoyReadDimens.shapeChip,
                        contentPadding = JoyReadDimens.buttonContentPaddingCompact,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFFFEF3C7),
                            contentColor = Color(0xFF06373A)
                        ),
                        modifier = Modifier.height(JoyReadDimens.buttonHeightCompact)
                    ) {
                        Text(
                            text = if (isLoggedIn) "退出登录" else "登录/注册",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // 今日目标圆环仪表 + 实时线性进度
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color.White.copy(alpha = 0.1f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier.size(52.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Canvas(modifier = Modifier.size(48.dp)) {
                                val stroke = 5.dp.toPx()
                                drawArc(
                                    color = Color.White.copy(alpha = 0.2f),
                                    startAngle = -90f,
                                    sweepAngle = 360f,
                                    useCenter = false,
                                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                                )
                                drawArc(
                                    color = Color(0xFFFBBF24),
                                    startAngle = -90f,
                                    sweepAngle = (360f * animatedTodayProgress).coerceAtLeast(if (todayDurationSeconds > 0) 10f else 0f),
                                    useCenter = false,
                                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                                )
                            }
                            Text(
                                text = "${(animatedTodayProgress * 100).toInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFFFEF3C7),
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    // 不满 1 分钟时显示秒数，和左侧百分比保持一致（原来显示「0 分钟」却有 2%）
                                    text = if (todayDurationSeconds < 60) {
                                        "今日 $todayDurationSeconds 秒 / $dailyGoalMin 分钟"
                                    } else {
                                        "今日 $todayMinutes / $dailyGoalMin 分钟"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "累计 ${formatShortDuration(totalDurationSeconds)} · ${totalWordsRead}字",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFFCCFBF1)
                                )
                            }
                            LinearProgressIndicator(
                                progress = { animatedTodayProgress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(JoyReadDimens.shapeChip),
                                color = Color(0xFFFBBF24),
                                trackColor = Color.White.copy(alpha = 0.2f),
                                strokeCap = StrokeCap.Round
                            )
                        }
                    }
                }
            }
        }

        // 2. 三联真实指标卡（首装：0 天连读、0 张保护卡、读速待真实阅读样本测算）
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            StatMetricTile(
                label = "连续达标",
                value = "$streakDays",
                unit = "天",
                accent = JoyReadPalette.PinePrimary,
                modifier = Modifier.weight(1f)
            )
            StatMetricTile(
                label = "连胜保护卡",
                value = "$freezeCards",
                unit = "张可用",
                accent = JoyReadPalette.SkyInfo,
                modifier = Modifier.weight(1f)
            )
            StatMetricTile(
                label = "平滑读速",
                value = if (readingSpeedMeasured) "$emaCpm" else "—",
                unit = if (readingSpeedMeasured) "字/分" else "测算中",
                accent = JoyReadPalette.AmberGold,
                modifier = Modifier.weight(1f)
            )
        }

        // 3. 近 7 日阅读时长柱状图 + 近 28 天真实阅读热力矩阵（完全依据 Room local_daily_stat 真实记录绘制）
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f))
        ) {
            Column(
                modifier = Modifier.padding(JoyReadDimens.cardPadding),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("近 7 日阅读时长与 28 天热力图", style = MaterialTheme.typography.titleMedium)

                // D9：复习与专注的概览，用真实的每日统计汇总，不做任何估算
                val reviewToday = dailyStats.firstOrNull { it.date == LocalDate.now().toString() }?.cardsReviewed ?: 0
                val reviewWeek = dailyStats.filter {
                    runCatching { LocalDate.parse(it.date) >= LocalDate.now().minusDays(6) }.getOrDefault(false)
                }.sumOf { it.cardsReviewed }
                val pomodoroWeek = dailyStats.filter {
                    runCatching { LocalDate.parse(it.date) >= LocalDate.now().minusDays(6) }.getOrDefault(false)
                }.sumOf { it.pomodoroCount }
                Text(
                    text = "今日复习 $reviewToday 张 · 近 7 日复习 $reviewWeek 张 · 番茄钟 $pomodoroWeek 个",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // BUG-37：「今天」不能只在首次进入时算一次 —— 应用开着跨过零点后，
                // 7 日柱状图和热力图会一直停在昨天。这里每分钟检查一次日期变化。
                var today by remember { mutableStateOf(LocalDate.now()) }
                LaunchedEffect(Unit) {
                    while (true) {
                        kotlinx.coroutines.delay(60_000L)
                        val now = LocalDate.now()
                        if (now != today) today = now
                    }
                }
                val shortFmt = remember { DateTimeFormatter.ofPattern("MM/dd") }
                val last7Days = remember(today, statsMap) {
                    (6 downTo 0).map { offset ->
                        val d = today.minusDays(offset.toLong())
                        val sec = statsMap[d.toString()]?.durationSeconds ?: 0
                        d.format(shortFmt) to sec
                    }
                }
                val maxBarSec = (last7Days.maxOfOrNull { it.second } ?: 0).coerceAtLeast(dailyGoalMin * 60)

                // 7 日柱状图（带底部胶囊轨道与今日高亮标记）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(100.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom
                ) {
                    last7Days.forEachIndexed { idx, (dateLabel, secs) ->
                        val isTodayCol = idx == last7Days.lastIndex
                        val targetRatio = (secs.toFloat() / maxBarSec.toFloat()).coerceIn(0.08f, 1f)
                        val animatedRatio by animateFloatAsState(
                            targetValue = targetRatio,
                            animationSpec = tween(durationMillis = 420),
                            label = "barRatio_$idx"
                        )
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = formatShortDuration(secs),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (secs > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = if (secs > 0) FontWeight.SemiBold else FontWeight.Normal
                            )
                            Box(
                                modifier = Modifier
                                    .width(18.dp)
                                    .height(54.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
                                contentAlignment = Alignment.BottomCenter
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height((54 * animatedRatio).dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(
                                            if (secs > 0) {
                                                Brush.verticalGradient(
                                                    listOf(JoyReadPalette.JadeBright, MaterialTheme.colorScheme.primary)
                                                )
                                            } else {
                                                Brush.verticalGradient(
                                                    listOf(
                                                        MaterialTheme.colorScheme.surfaceVariant,
                                                        MaterialTheme.colorScheme.surfaceVariant
                                                    )
                                                )
                                            }
                                        )
                                )
                            }
                            Text(
                                text = if (isTodayCol) "今日" else dateLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isTodayCol) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = if (isTodayCol) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))

                // 28 天真实阅读热力矩阵 + 强度图例
                val last28Levels = remember(today, statsMap, dailyGoalMin) {
                    (27 downTo 0).map { offset ->
                        val d = today.minusDays(offset.toLong())
                        val st = statsMap[d.toString()]
                        val sec = st?.durationSeconds ?: 0
                        val goalSec = (dailyGoalMin * 60).coerceAtLeast(600)
                        when {
                            st?.usedStreakFreeze == true && sec == 0 -> -1 // 冰冻保护态
                            sec <= 0 -> 0
                            sec < goalSec / 3 -> 1
                            sec < (goalSec * 2) / 3 -> 2
                            sec < goalSec -> 3
                            else -> 4
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "28 天阅读热力矩阵",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("少", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        listOf(0, 1, 2, 3, 4).forEach { lvl ->
                            val swatch = when (lvl) {
                                0 -> MaterialTheme.colorScheme.surfaceVariant
                                1 -> MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
                                2 -> MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                                3 -> MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)
                                else -> MaterialTheme.colorScheme.primary
                            }
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(swatch)
                            )
                        }
                        Text("多", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        // 与热力格里的蓝色保护态一致，说明这不是阅读记录
                        Spacer(modifier = Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(JoyReadPalette.SkyInfo.copy(alpha = 0.55f))
                        )
                        Text("保护卡", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    last28Levels.chunked(7).forEachIndexed { rowIdx, week ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            week.forEachIndexed { colIdx, level ->
                                val isTodayCell = rowIdx == 3 && colIdx == week.lastIndex
                                val cellColor = when (level) {
                                    -1 -> JoyReadPalette.SkyInfo.copy(alpha = 0.55f)
                                    0 -> MaterialTheme.colorScheme.surfaceVariant
                                    1 -> MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
                                    2 -> MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                                    3 -> MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)
                                    else -> MaterialTheme.colorScheme.primary
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(19.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(cellColor)
                                        .then(
                                            if (isTodayCell) {
                                                Modifier.border(
                                                    width = 1.5.dp,
                                                    color = JoyReadPalette.AmberGold,
                                                    shape = RoundedCornerShape(6.dp)
                                                )
                                            } else Modifier
                                        )
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (totalDurationSeconds == 0) {
                            "尚未产生阅读时长，打开书架读满 15 秒即可点亮今日热力方格"
                        } else {
                            "每月自动获赠 1 张连胜保护卡，告别偶发忙碌断签焦虑"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = onUseFreezeCard,
                        enabled = freezeCards > 0,
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = JoyReadDimens.buttonContentPaddingCompact,
                        modifier = Modifier.height(JoyReadDimens.buttonHeightCompact)
                    ) {
                        Text("保护昨日连胜", style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        // 4. 每日目标设定、6 枚真实成就勋章墙与书摘金句卡片工坊入口
        val unlockedCount = badges.count { it.unlocked }
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f))
        ) {
            Column(
                modifier = Modifier.padding(JoyReadDimens.cardPadding),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("每日阅读目标", style = MaterialTheme.typography.titleMedium)
                    val estWords = "%.1f".format((goalSlider.toInt() * emaCpm) / 1000.0)
                    Text(
                        text = "${goalSlider.toInt()} 分钟 · 约 ${estWords}k 字",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                Slider(
                    value = goalSlider,
                    onValueChange = {
                        goalSlider = it
                        onUpdateDailyGoal(it.toInt())
                    },
                    valueRange = 10f..120f,
                    steps = 21,
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.primary,
                        activeTrackColor = MaterialTheme.colorScheme.primary
                    )
                )

                // 每日目标 1 键快捷档位
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(15, 30, 45, 60).forEach { presetMin ->
                        val activePreset = goalSlider.toInt() == presetMin
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clip(JoyReadDimens.shapeChip)
                                .clickable {
                                    goalSlider = presetMin.toFloat()
                                    onUpdateDailyGoal(presetMin)
                                },
                            shape = JoyReadDimens.shapeChip,
                            color = if (activePreset) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                            }
                        ) {
                            Box(
                                modifier = Modifier.padding(vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${presetMin}分钟",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (activePreset) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    fontWeight = if (activePreset) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "阅读成就勋章（已点亮 $unlockedCount / ${badges.size}）",
                        style = MaterialTheme.typography.labelLarge
                    )
                    Text(
                        text = "打开书摘金句工坊 →",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable { onOpenQuoteWorkshop() }
                    )
                }

                val isDarkBadges = isSystemInDarkTheme()
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    badges.chunked(2).forEach { badgeRow ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            badgeRow.forEach { badge ->
                                Surface(
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (badge.unlocked) {
                                        if (isDarkBadges) JoyReadPalette.AmberDarkSoft else JoyReadPalette.AmberSoft.copy(alpha = 0.85f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                    },
                                    border = BorderStroke(
                                        width = if (badge.unlocked) 1.dp else 0.75.dp,
                                        color = if (badge.unlocked) JoyReadPalette.AmberGold else MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
                                    )
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = if (badge.unlocked) "✦ ${badge.badgeName}" else "◇ ${badge.badgeName}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (badge.unlocked) FontWeight.Bold else FontWeight.Medium,
                                            color = if (badge.unlocked) {
                                                if (isDarkBadges) Color(0xFFFCD34D) else JoyReadPalette.AmberInk
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = badge.description,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            if (badgeRow.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }

        // 5. 云端同步、在线设备管理与真实 .zip 数据主权归档
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f))
        ) {
            Column(
                modifier = Modifier.padding(JoyReadDimens.cardPadding),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_cloud_sync),
                            contentDescription = "同步",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text("云端同步与个人数据主权", style = MaterialTheme.typography.titleMedium)
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (pendingSyncCount == 0) JoyReadPalette.EmeraldSoft else JoyReadPalette.AmberSoft
                    ) {
                        Text(
                            text = if (pendingSyncCount == 0) "本地队列已清" else "待同步 $pendingSyncCount 项",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (pendingSyncCount == 0) JoyReadPalette.EmeraldOk else JoyReadPalette.AmberInk,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onManualSync,
                        modifier = Modifier
                            .weight(1f)
                            .height(JoyReadDimens.buttonHeight),
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = JoyReadDimens.buttonContentPadding
                    ) {
                        Text("立即云同步", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Button(
                        onClick = onExportZipArchive,
                        modifier = Modifier
                            .weight(1f)
                            .height(JoyReadDimens.buttonHeight),
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = JoyReadDimens.buttonContentPadding
                    ) {
                        Text("导出全量 ZIP", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                // BUG-01：有改动被服务端拒绝且重试超限时，必须让用户看到并能重新排队
                if (deadSyncCount > 0) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = JoyReadPalette.RoseAlert.copy(alpha = 0.12f)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "有 $deadSyncCount 条改动未能同步（已保存在本机）",
                                style = MaterialTheme.typography.bodySmall,
                                color = JoyReadPalette.RoseAlert,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onRetryDeadSync) {
                                Text("重试", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }

                // 整齐的 2×2 辅助治理功能入口
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ProfileUtilityChip(
                            label = "配置云端服务器",
                            modifier = Modifier.weight(1f),
                            onClick = { showServerDialog = true }
                        )
                        ProfileUtilityChip(
                            label = "在线设备管理",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                onRefreshDevices()
                                showDevicesDialog = true
                            }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ProfileUtilityChip(
                            label = "导出诊断日志",
                            modifier = Modifier.weight(1f),
                            onClick = onExportDiagnostics
                        )
                        ProfileUtilityChip(
                            label = "意见反馈 / 报修",
                            modifier = Modifier.weight(1f),
                            onClick = onSendFeedback
                        )
                    }
                }
            }
        }

        // 6. 应用商店隐私合规、协议查阅与账号/数据注销重置中心
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f))
        ) {
            Column(
                modifier = Modifier.padding(JoyReadDimens.cardPadding),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("隐私合规与账号安全", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(0 to "《隐私政策》", 1 to "《用户服务协议》").forEach { (tabIdx, title) ->
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { legalDialogTab = tabIdx },
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.52f),
                            border = BorderStroke(JoyReadDimens.borderHairline, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "›",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "彻底擦除本地笔记、缓存书籍与账号凭证",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { showResetConfirmDialog = true }) {
                        Text("注销/清空数据", color = MaterialTheme.colorScheme.error, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }

    legalDialogTab?.let { tab ->
        LegalDocumentDialog(initialTab = tab, onDismiss = { legalDialogTab = null })
    }

    if (showServerDialog) {
        var urlInput by remember(serverBaseUrl) { mutableStateOf(serverBaseUrl) }
        Dialog(onDismissRequest = { showServerDialog = false }) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(JoyReadDimens.dialogPadding),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("配置云端 API 网关地址", style = MaterialTheme.typography.titleLarge)
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        label = { Text("服务端地址（以 /api/v1/ 结尾）") },
                        textStyle = joyReadInputTextStyle()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = { showServerDialog = false },
                            modifier = Modifier
                                .weight(1f)
                                .height(JoyReadDimens.buttonHeight),
                            shape = RoundedCornerShape(999.dp),
                            contentPadding = JoyReadDimens.buttonContentPadding
                        ) { Text("取消", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        Button(
                            onClick = {
                                onUpdateServerUrl(urlInput)
                                showServerDialog = false
                            },
                            modifier = Modifier
                                .weight(1.25f)
                                .height(JoyReadDimens.buttonHeight),
                            shape = RoundedCornerShape(999.dp),
                            contentPadding = JoyReadDimens.buttonContentPadding
                        ) { Text("保存", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }
        }
    }

    if (showDevicesDialog) {
        Dialog(onDismissRequest = { showDevicesDialog = false }) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(JoyReadDimens.dialogPadding),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("在线授权设备管理", style = MaterialTheme.typography.titleLarge)
                    if (!isLoggedIn) {
                        Text(
                            text = "当前为本机离线模式（1 台本地设备运行中）。登录云端账号后可查看并远程移除其他终端登录会话。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else if (onlineDevices.isEmpty()) {
                        Text("当前仅本台 Android 设备在线。", style = MaterialTheme.typography.bodySmall)
                    } else {
                        onlineDevices.forEach { dev ->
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
                                        Text("${dev.deviceName} (${dev.platform})", style = MaterialTheme.typography.titleSmall)
                                        Text("标识：${dev.deviceId.take(14)}", style = MaterialTheme.typography.bodySmall)
                                    }
                                    TextButton(onClick = { onRevokeDevice(dev.id) }) {
                                        Text("下线", color = MaterialTheme.colorScheme.error, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                    Button(
                        onClick = { showDevicesDialog = false },
                        modifier = Modifier.fillMaxWidth().height(JoyReadDimens.buttonHeight),
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = JoyReadDimens.buttonContentPadding
                    ) { Text("完成", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
        }
    }

    if (showResetConfirmDialog) {
        Dialog(onDismissRequest = { showResetConfirmDialog = false }) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(JoyReadDimens.dialogPadding),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("确认注销并清空全部数据？", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = "该操作将退出当前账号、删除所有本地导入书籍、划线批注、复习记录与统计时长，并恢复至应用首次下载时的初始状态（建议先导出 ZIP 归档备份）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = { showResetConfirmDialog = false },
                            modifier = Modifier
                                .weight(1f)
                                .height(JoyReadDimens.buttonHeight),
                            shape = RoundedCornerShape(999.dp),
                            contentPadding = JoyReadDimens.buttonContentPadding
                        ) { Text("取消", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        Button(
                            onClick = {
                                showResetConfirmDialog = false
                                onResetAllData()
                            },
                            modifier = Modifier
                                .weight(1.3f)
                                .height(JoyReadDimens.buttonHeight),
                            shape = RoundedCornerShape(999.dp),
                            contentPadding = JoyReadDimens.buttonContentPadding,
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                        ) {
                            Text("确认清空", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileUtilityChip(
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick() },
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(JoyReadDimens.borderHairline, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun StatMetricTile(
    label: String,
    value: String,
    unit: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(JoyReadDimens.borderHairline, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
        elevation = CardDefaults.cardElevation(defaultElevation = JoyReadDimens.cardElevation)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(accent)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                color = accent,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = unit,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** 时长短格式：不满 1 分钟显示秒（15s），否则显示分钟（12m），满 1 小时显示 1h05m。 */
private fun formatShortDuration(seconds: Int): String = when {
    seconds < 60 -> "${seconds.coerceAtLeast(0)}s"
    seconds < 3600 -> "${seconds / 60}m"
    else -> "${seconds / 3600}h${"%02d".format((seconds % 3600) / 60)}m"
}
