package com.joyread.android.ui.club

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.joyread.android.R
import com.joyread.android.data.local.LocalBookEntity
import com.joyread.android.data.local.LocalClubEntity
import com.joyread.android.data.local.LocalClubPostEntity
import com.joyread.android.data.local.LocalProgressEntity
import com.joyread.android.ui.theme.JoyReadDimens
import com.joyread.android.ui.theme.JoyReadPalette
import kotlin.math.abs
import com.joyread.android.ui.theme.joyReadInputTextStyle

data class ClubPostUi(
    val id: Long,
    val author: String,
    val bookTitle: String,
    val progressPct: Double,
    val content: String
)

/**
 * Android 共读圈与真实阅读进度锁防剧透界面（对应 FR-06 / 创新点四）
 * - 支持小组切换、创建防剧透共读小组（生成邀请码）、凭邀请码加入小组以及绑定章节序号发布想法；
 * - 严格按用户在 Room 中对应书籍的真实阅读进度（首次下载为 0% 第 0 章）折叠超前章节想法，标注“读至第 X 章自动解锁”。
 */
@Composable
fun ClubScreen(
    clubs: List<LocalClubEntity>,
    clubPosts: List<LocalClubPostEntity>,
    books: List<LocalBookEntity>,
    progressByBookId: Map<Long, LocalProgressEntity>,
    onCreateClub: (book: LocalBookEntity, name: String, desc: String, spoilerGuard: Boolean) -> Unit,
    onJoinClub: (inviteCode: String) -> Unit,
    onPublishPost: (club: LocalClubEntity, chapterIndex: Int, quote: String, content: String) -> Unit,
    /** BUG-39：重新投递发送失败的共读想法 */
    onRetryPost: (post: LocalClubPostEntity) -> Unit = {}
) {
    val unlockedMap = remember { mutableStateMapOf<Long, Boolean>() }
    var selectedClubId by remember(clubs) {
        mutableLongStateOf(clubs.firstOrNull()?.clubId ?: 0L)
    }
    var showCreateClubDialog by remember { mutableStateOf(false) }
    var showJoinClubDialog by remember { mutableStateOf(false) }
    var showPublishDialog by remember { mutableStateOf(false) }

    val activeClub = remember(clubs, selectedClubId) {
        clubs.find { it.clubId == selectedClubId } ?: clubs.firstOrNull()
    }
    val activePosts = remember(clubPosts, activeClub) {
        if (activeClub == null) emptyList()
        else clubPosts.filter { it.clubId == activeClub.clubId }
    }

    // 真实读取当前用户对本书的已读章节与进度百分比（下载初始未读时均为 0）
    val viewerProgress = activeClub?.let { progressByBookId[it.bookId] }
    val viewerPct = (viewerProgress?.progressPct ?: 0.0).coerceIn(0.0, 100.0)
    val viewerChapter = if (viewerProgress == null || viewerPct <= 0.0) {
        0
    } else {
        viewerProgress.currentChapterIndex.coerceAtLeast(1)
    }

    val safeCount = remember(activePosts, viewerChapter, viewerPct, activeClub) {
        // BUG-43：防剧透只按章节判断。百分比在不同设备上的算法曾经不一致（见 BUG-04），
        // 用它做「或」条件会导致提前解锁、把后面的情节剧透出来。
        if (activeClub?.spoilerGuardEnabled != true) activePosts.size
        else activePosts.count { it.isSelfPost || it.unlockChapterIndex <= viewerChapter }
    }
    val guardedCount = (activePosts.size - safeCount).coerceAtLeast(0)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(JoyReadDimens.listItemSpacing)
    ) {
        // 1. 顶部共读页眉与创建/加入按钮
        item(key = "club_top_bar") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "防剧透共读圈",
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = "想法绑定章节进度锁 · 超前讨论自动折叠",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = { showJoinClubDialog = true },
                            modifier = Modifier.height(JoyReadDimens.buttonHeightCompact),
                            shape = RoundedCornerShape(999.dp),
                            contentPadding = JoyReadDimens.buttonContentPaddingCompact
                        ) {
                            Text("加入", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Button(
                            onClick = { showCreateClubDialog = true },
                            modifier = Modifier.height(JoyReadDimens.buttonHeightCompact),
                            shape = RoundedCornerShape(999.dp),
                            contentPadding = JoyReadDimens.buttonContentPaddingCompact
                        ) {
                            Text("+ 建小组", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }

                // 共读小组切换胶囊栏
                if (clubs.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(clubs, key = { it.clubId }) { club ->
                            val selected = activeClub?.clubId == club.clubId
                            FilterChip(
                                selected = selected,
                                onClick = { selectedClubId = club.clubId },
                                shape = RoundedCornerShape(20.dp),
                                label = { Text(club.name, style = MaterialTheme.typography.labelMedium) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                    containerColor = MaterialTheme.colorScheme.surface
                                ),
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) Color.Transparent else MaterialTheme.colorScheme.outline
                                )
                            )
                        }
                    }
                }
            }
        }

        // 2. 当前共读小组进度锁仪表横幅
        if (activeClub != null) {
            item(key = "active_club_banner") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .shadow(5.dp, RoundedCornerShape(22.dp), ambientColor = JoyReadPalette.PineDeep)
                        .clip(RoundedCornerShape(22.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFF063234), JoyReadPalette.PinePrimary, Color(0xFF13887D))
                            )
                        )
                ) {
                    Canvas(modifier = Modifier.matchParentSize()) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(Color(0xFFFBBF24).copy(alpha = 0.14f), Color.Transparent),
                                center = Offset(size.width * 0.9f, size.height * 0.16f),
                                radius = size.width * 0.46f
                            ),
                            radius = size.width * 0.46f,
                            center = Offset(size.width * 0.9f, size.height * 0.16f)
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = 0.06f),
                            radius = size.height * 0.7f,
                            center = Offset(size.width * 0.86f, size.height * 0.95f),
                            style = Stroke(width = 1.5f)
                        )
                    }
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // 原来书名、邀请码、进度三样挤在同一行，邀请码胶囊被压成一列竖排文字。
                        // 改为：小组名 → 书名（各占整行）→ 邀请码与进度两个胶囊同排、左右分开。
                        val clubCtx = LocalContext.current
                        var copiedInvite by remember(activeClub.clubId) { mutableStateOf(false) }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = activeClub.name,
                                style = MaterialTheme.typography.titleLarge,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "《${activeClub.bookTitle}》",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFFCCFBF1),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = JoyReadDimens.shapeChip,
                                color = Color.White.copy(alpha = 0.14f),
                                modifier = Modifier
                                    .clip(JoyReadDimens.shapeChip)
                                    .clickable {
                                        val cm = clubCtx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        cm?.setPrimaryClip(ClipData.newPlainText("JoyRead Club Invite", activeClub.inviteCode))
                                        copiedInvite = true
                                    }
                            ) {
                                Text(
                                    text = if (copiedInvite) "已复制 ${activeClub.inviteCode} ✓" else "邀请码 ${activeClub.inviteCode} · 复制",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFFFEF3C7),
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                            Spacer(modifier = Modifier.weight(1f))
                            Surface(
                                shape = JoyReadDimens.shapeChip,
                                color = Color.White.copy(alpha = 0.16f)
                            ) {
                                Text(
                                    text = if (viewerChapter == 0) "我的进度 0%（未读）" else "已读至第 $viewerChapter 章 (${viewerPct.toInt()}%)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFFFEF3C7),
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }

                        LinearProgressIndicator(
                            progress = { (viewerPct / 100.0).toFloat().coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(999.dp)),
                            color = Color(0xFFFBBF24),
                            trackColor = Color.White.copy(alpha = 0.22f),
                            strokeCap = StrokeCap.Round
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "已解锁 $safeCount 条 · 防剧透保护 $guardedCount 条",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFCCFBF1),
                                textAlign = TextAlign.Start,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                // 占满按钮左侧剩余空间，按钮始终贴右、不被挤变形
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 10.dp)
                            )
                            Button(
                                onClick = { showPublishDialog = true },
                                shape = RoundedCornerShape(999.dp),
                                contentPadding = JoyReadDimens.buttonContentPaddingCompact,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFFFEF3C7),
                                    contentColor = Color(0xFF06373A)
                                ),
                                modifier = Modifier.height(JoyReadDimens.buttonHeightCompact)
                            ) {
                                Text("+ 发表本章想法", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            // 3. 讨论流列表
            items(activePosts, key = { it.postId }) { post ->
                // BUG-43：只按章节判断是否剧透（百分比仅用于展示，不参与解锁判断）
                val exceedsChapter = activeClub.spoilerGuardEnabled &&
                    !post.isSelfPost &&
                    post.unlockChapterIndex > viewerChapter
                val manuallyUnlocked = unlockedMap[post.postId] == true
                val folded = exceedsChapter && !manuallyUnlocked

                ClubChapterPostCard(
                    post = post,
                    exceedsViewer = exceedsChapter,
                    isSpoilerFolded = folded,
                    onUnlock = { unlockedMap[post.postId] = true },
                    onRefold = { unlockedMap[post.postId] = false },
                    onRetryPost = onRetryPost
                )
            }
        } else {
            item(key = "empty_club_guide") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_shield_lock),
                                contentDescription = "防剧透共读",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                        Text("尚未加入任何共读小组", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = if (books.isEmpty()) {
                                "请先在「书架」导入电子书或一键添加公版试读书，即可围绕书目发起开启章节防剧透锁的共读小组；也可凭书友分享的 8 位邀请码直接加入。"
                            } else {
                                "点击右上角「+ 建小组」即可为您书架中的任意藏书创建章节防剧透共读圈，或输入邀请码加入同伴小组。"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }

    if (showCreateClubDialog) {
        if (books.isNotEmpty()) {
            CreateClubModal(
                books = books,
                onSubmit = { book, name, desc, guard ->
                    onCreateClub(book, name, desc, guard)
                    showCreateClubDialog = false
                },
                onDismiss = { showCreateClubDialog = false }
            )
        } else {
            Dialog(onDismissRequest = { showCreateClubDialog = false }) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(JoyReadDimens.dialogPadding),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("需先添加共读书籍", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = "您的书架当前为空。请先前往「书架」导入本地 EPUB/PDF/TXT 书籍或一键体验内置公版试读书，随后即可发起该书的防剧透共读小组。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = { showCreateClubDialog = false },
                            modifier = Modifier.fillMaxWidth().height(JoyReadDimens.buttonHeight),
                            shape = RoundedCornerShape(999.dp),
                            contentPadding = JoyReadDimens.buttonContentPadding
                        ) {
                            Text("我知道了", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }

    if (showJoinClubDialog) {
        JoinClubModal(
            onSubmit = { code ->
                onJoinClub(code)
                showJoinClubDialog = false
            },
            onDismiss = { showJoinClubDialog = false }
        )
    }

    if (showPublishDialog && activeClub != null) {
        val clubBook = books.find { it.bookId == activeClub.bookId }
        val maxCh = (clubBook?.totalChapters ?: 4).coerceAtLeast(1)
        PublishClubThoughtModal(
            club = activeClub,
            defaultChapter = viewerChapter.coerceIn(1, maxCh),
            maxChapters = maxCh,
            onSubmit = { chIdx, quote, content ->
                onPublishPost(activeClub, chIdx, quote, content)
                showPublishDialog = false
            },
            onDismiss = { showPublishDialog = false }
        )
    }
}

@Composable
private fun ClubChapterPostCard(
    post: LocalClubPostEntity,
    exceedsViewer: Boolean,
    isSpoilerFolded: Boolean,
    onUnlock: () -> Unit,
    onRefold: () -> Unit,
    onRetryPost: (LocalClubPostEntity) -> Unit = {}
) {
    val avatarColors = listOf(
        Color(0xFF0F766E),
        Color(0xFF2563EB),
        Color(0xFFB45309),
        Color(0xFF6D28D9),
        Color(0xFF0F4C81)
    )
    val avatarBg = avatarColors[abs(post.authorName.hashCode()) % avatarColors.size]
    val initialChar = post.authorName.firstOrNull()?.toString() ?: "书"

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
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
                            text = if (post.isSelfPost) "${post.authorName}（我）" else post.authorName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "绑定第 ${post.unlockChapterIndex} 章（进度 ${post.unlockProgressPct.toInt()}%）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        // BUG-39：发送中/发送失败要看得见，失败还能点重试
                        if (post.isSelfPost && post.deliveryStatus != "SENT") {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = if (post.deliveryStatus == "PENDING") "发送中…" else "发送失败",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (post.deliveryStatus == "PENDING") {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    } else {
                                        JoyReadPalette.RoseAlert
                                    }
                                )
                                if (post.deliveryStatus == "FAILED") {
                                    TextButton(
                                        onClick = { onRetryPost(post) },
                                        contentPadding = PaddingValues(horizontal = 6.dp)
                                    ) {
                                        Text("重试", style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }

                val isDark = isSystemInDarkTheme()
                val pillBg = if (exceedsViewer) {
                    if (isDark) JoyReadPalette.AmberDarkSoft else JoyReadPalette.AmberSoft
                } else {
                    if (isDark) JoyReadPalette.EmeraldDarkSoft else JoyReadPalette.EmeraldSoft
                }
                val pillFg = if (exceedsViewer) {
                    if (isDark) Color(0xFFFCD34D) else JoyReadPalette.AmberInk
                } else {
                    if (isDark) Color(0xFF6EE7B7) else JoyReadPalette.EmeraldOk
                }
                val pillText = when {
                    isSpoilerFolded -> "读至第${post.unlockChapterIndex}章解锁"
                    exceedsViewer -> "已手动展开"
                    else -> "同频可读"
                }
                Surface(shape = JoyReadDimens.shapeChip, color = pillBg) {
                    Text(
                        text = pillText,
                        style = MaterialTheme.typography.labelSmall,
                        color = pillFg,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            AnimatedContent(
                targetState = isSpoilerFolded,
                transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(150)) },
                label = "spoilerShieldTransition"
            ) { folded ->
                val isDarkCard = isSystemInDarkTheme()
                if (folded) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = if (isDarkCard) JoyReadPalette.AmberDarkSoft.copy(alpha = 0.75f) else JoyReadPalette.AmberSoft.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, JoyReadPalette.AmberGold.copy(alpha = 0.42f))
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
                                    contentDescription = "防剧透保护",
                                    tint = JoyReadPalette.AmberGold,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "该书友想法包含第 ${post.unlockChapterIndex} 章情节内容，已开启防剧透保护。您在书架阅读至第 ${post.unlockChapterIndex} 章后将自动解锁。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isDarkCard) Color(0xFFFDE68A) else JoyReadPalette.AmberInk
                                )
                            }
                            Button(
                                onClick = onUnlock,
                                shape = JoyReadDimens.shapeChip,
                                contentPadding = JoyReadDimens.buttonContentPaddingCompact,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = JoyReadPalette.AmberGold,
                                    contentColor = Color.White
                                ),
                                modifier = Modifier.height(JoyReadDimens.buttonHeightCompact)
                            ) {
                                Text("忽略剧透，临时查看", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (post.quoteText.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(3.dp)
                                            .height(26.dp)
                                            .clip(JoyReadDimens.shapeChip)
                                            .background(MaterialTheme.colorScheme.primary)
                                    )
                                    Text(
                                        text = "“${post.quoteText}”",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        Text(
                            text = post.content,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (exceedsViewer) {
                            Text(
                                text = "重新折叠恢复防剧透保护",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.clickable { onRefold() }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CreateClubModal(
    books: List<LocalBookEntity>,
    onSubmit: (LocalBookEntity, String, String, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedBook by remember { mutableStateOf(books.first()) }
    var name by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    var spoilerGuard by remember { mutableStateOf(true) }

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
                Text("发起防剧透共读小组", style = MaterialTheme.typography.titleLarge)
                Text("选择共读书目", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(books) { b ->
                        FilterChip(
                            selected = selectedBook.bookId == b.bookId,
                            onClick = { selectedBook = b },
                            label = {
                                Text(
                                    text = b.title.take(12),
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        )
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    label = { Text("共读小组名称") },
                    textStyle = joyReadInputTextStyle()
                )
                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    label = { Text("小组共读简介（可选）") },
                    textStyle = joyReadInputTextStyle()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("开启章节阅读进度防剧透锁", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = spoilerGuard, onCheckedChange = { spoilerGuard = it })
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
                        Text("取消", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Button(
                        onClick = { onSubmit(selectedBook, name, desc, spoilerGuard) },
                        modifier = Modifier
                            .weight(1.35f)
                            .height(JoyReadDimens.buttonHeight),
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = JoyReadDimens.buttonContentPadding
                    ) {
                        Text("创建小组", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun JoinClubModal(
    onSubmit: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var code by remember { mutableStateOf("") }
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
                Text("凭邀请码加入共读小组", style = MaterialTheme.typography.titleLarge)
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    label = { Text("8 位共读邀请码") },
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
                        onClick = { onSubmit(code) },
                        modifier = Modifier
                            .weight(1.25f)
                            .height(JoyReadDimens.buttonHeight),
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = JoyReadDimens.buttonContentPadding
                    ) {
                        Text("加入小组", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun PublishClubThoughtModal(
    club: LocalClubEntity,
    defaultChapter: Int,
    maxChapters: Int,
    onSubmit: (chapterIdx: Int, quote: String, content: String) -> Unit,
    onDismiss: () -> Unit
) {
    var chapterIdx by remember { mutableIntStateOf(defaultChapter) }
    var quote by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }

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
                Text("发表章节共读想法", style = MaterialTheme.typography.titleLarge)
                Text(
                    text = "《${club.bookTitle}》 · 选择该想法所属章节（未读至该章的书友将自动防剧透折叠）：",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { chapterIdx = (chapterIdx - 1).coerceAtLeast(1) },
                        modifier = Modifier.size(JoyReadDimens.buttonHeight),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(0.dp)
                    ) { Text("-", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    Text(
                        text = "第 $chapterIdx / $maxChapters 章",
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        onClick = { chapterIdx = (chapterIdx + 1).coerceAtMost(maxChapters) },
                        modifier = Modifier.size(JoyReadDimens.buttonHeight),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(0.dp)
                    ) { Text("+", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                OutlinedTextField(
                    value = quote,
                    onValueChange = { quote = it },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    label = { Text("关联原文摘录（可选）") },
                    textStyle = joyReadInputTextStyle()
                )
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    label = { Text("我的共读感悟与提问") },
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
                        onClick = { onSubmit(chapterIdx, quote, content) },
                        modifier = Modifier
                            .weight(1.35f)
                            .height(JoyReadDimens.buttonHeight),
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = JoyReadDimens.buttonContentPadding
                    ) {
                        Text("带锁发布", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
