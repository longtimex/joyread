package com.joyread.android.ui.club

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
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
import com.joyread.android.ui.theme.JoyReadPalette
import kotlin.math.abs

data class ClubPostUi(
    val id: Long,
    val author: String,
    val bookTitle: String,
    val progressPct: Double,
    val content: String
)

/**
 * Android 共读圈与进度防剧透保护界面（墨韵书香重构版：进度护盾仪表卡、书友多彩首字头像与琥珀防剧透折叠舱）
 */
@Composable
fun ClubScreen(
    viewerProgressPct: Double,
    posts: List<ClubPostUi>
) {
    val unlockedMap = remember { mutableStateMapOf<Long, Boolean>() }
    val safeCount = remember(posts, viewerProgressPct) {
        posts.count { it.progressPct <= viewerProgressPct }
    }
    val guardedCount = (posts.size - safeCount).coerceAtLeast(0)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. 页面标题
        item(key = "club_header") {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "书友共读圈",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "按个人阅读进度智能过滤超前讨论，安心交流零剧透",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // 2. 防剧透护盾水位线仪表卡
        item(key = "spoiler_shield_banner") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                JoyReadPalette.PineDeep,
                                JoyReadPalette.PinePrimary
                            )
                        )
                    )
                    .padding(18.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                                painter = painterResource(id = R.drawable.ic_shield_lock),
                                contentDescription = "防剧透护盾",
                                tint = Color(0xFFFBBF24),
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "防剧透护盾守护中",
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color.White.copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = "我的进度 ${"%.0f".format(viewerProgressPct)}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFFFEF3C7),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    LinearProgressIndicator(
                        progress = { (viewerProgressPct / 100.0).toFloat().coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp)),
                        color = Color(0xFFFBBF24),
                        trackColor = Color.White.copy(alpha = 0.2f),
                        strokeCap = StrokeCap.Round
                    )

                    Text(
                        text = "当前共有 $safeCount 条同频书评可直接阅读，已自动折叠 $guardedCount 条超前章节讨论。",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFCCFBF1)
                    )
                }
            }
        }

        // 3. 书友书评流
        items(posts, key = { it.id }) { post ->
            val exceedsViewer = post.progressPct > viewerProgressPct
            val isManuallyUnlocked = unlockedMap[post.id] == true
            val isSpoilerFolded = exceedsViewer && !isManuallyUnlocked

            ClubPostCard(
                post = post,
                viewerProgressPct = viewerProgressPct,
                exceedsViewer = exceedsViewer,
                isSpoilerFolded = isSpoilerFolded,
                onUnlock = { unlockedMap[post.id] = true },
                onRefold = { unlockedMap[post.id] = false }
            )
        }
    }
}

@Composable
private fun ClubPostCard(
    post: ClubPostUi,
    viewerProgressPct: Double,
    exceedsViewer: Boolean,
    isSpoilerFolded: Boolean,
    onUnlock: () -> Unit,
    onRefold: () -> Unit
) {
    val avatarColors = listOf(
        Color(0xFF0F766E),
        Color(0xFF2563EB),
        Color(0xFFB45309),
        Color(0xFF6D28D9),
        Color(0xFF0F4C81)
    )
    val avatarBg = avatarColors[(abs(post.author.hashCode()) % avatarColors.size)]
    val initialChar = post.author.firstOrNull()?.toString() ?: "书"

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 书友头像与书评进度标签行
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(avatarBg),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = initialChar,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Column {
                        Text(
                            text = post.author,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "《${post.bookTitle}》 · 读至 ${post.progressPct.toInt()}%",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                val pillBg = if (exceedsViewer) JoyReadPalette.AmberSoft else JoyReadPalette.EmeraldSoft
                val pillFg = if (exceedsViewer) JoyReadPalette.AmberInk else JoyReadPalette.EmeraldOk
                val pillText = when {
                    isSpoilerFolded -> "超前剧透"
                    exceedsViewer -> "已解锁"
                    else -> "同频可读"
                }

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = pillBg
                ) {
                    Text(
                        text = pillText,
                        style = MaterialTheme.typography.labelSmall,
                        color = pillFg,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            if (isSpoilerFolded) {
                // 琥珀防剧透保护隔离舱
                val aheadPct = (post.progressPct - viewerProgressPct).toInt().coerceAtLeast(1)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = JoyReadPalette.AmberSoft.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, JoyReadPalette.AmberGold.copy(alpha = 0.35f))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_shield_lock),
                                contentDescription = "已折叠",
                                tint = JoyReadPalette.AmberGold,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "该书评涉及后续章节情节（超前您约 $aheadPct%），已自动开启防剧透折叠保护。",
                                style = MaterialTheme.typography.bodySmall,
                                color = JoyReadPalette.AmberInk
                            )
                        }

                        Button(
                            onClick = onUnlock,
                            shape = RoundedCornerShape(999.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = JoyReadPalette.AmberGold,
                                contentColor = Color.White
                            )
                        ) {
                            Text(
                                text = "确认解锁查看",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
            } else {
                Text(
                    text = post.content,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )

                if (exceedsViewer) {
                    Text(
                        text = "收起并恢复防剧透保护",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onRefold() }
                            .padding(vertical = 2.dp)
                    )
                }
            }
        }
    }
}
