package com.joyread.android

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.joyread.android.data.local.LocalBookEntity
import com.joyread.android.data.local.LocalReviewCardEntity
import com.joyread.android.ui.bookshelf.BookshelfScreen
import com.joyread.android.ui.club.ClubPostUi
import com.joyread.android.ui.club.ClubScreen
import com.joyread.android.ui.reader.ReaderScreen
import com.joyread.android.ui.review.ReviewScreen
import com.joyread.android.ui.stats.ProfileStatsScreen
import com.joyread.android.ui.theme.JoyReadTheme
import com.joyread.android.ui.widget.JoyReadWidgetProvider

class MainActivity : ComponentActivity() {
    private val resumeBookIdState = mutableLongStateOf(-1L)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        resumeBookIdState.longValue =
            intent?.getLongExtra(JoyReadWidgetProvider.EXTRA_RESUME_BOOK_ID, -1L) ?: -1L
        setContent {
            JoyReadTheme {
                JoyReadAppRoot(initialResumeBookId = resumeBookIdState.longValue)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val bookId = intent.getLongExtra(JoyReadWidgetProvider.EXTRA_RESUME_BOOK_ID, -1L)
        if (bookId > 0L) {
            resumeBookIdState.longValue = bookId
        }
    }
}

private data class NavTabSpec(
    val label: String,
    @DrawableRes val iconRes: Int
)

@Composable
fun JoyReadAppRoot(initialResumeBookId: Long = -1L) {
    val sampleBooks = remember {
        listOf(
            LocalBookEntity(
                bookId = 1002L,
                title = "软件工程实践导论",
                author = "悦读云架构组",
                format = "EPUB",
                fileSha256 = "sha256-coldstart-1002",
                totalWords = 68000,
                localFilePath = "/offline/1002.epub",
                shelfGroup = "专业成长",
                cachedOffline = true
            ),
            LocalBookEntity(
                bookId = 1001L,
                title = "人类简史（导读公版）",
                author = "悦读云教研组",
                format = "EPUB",
                fileSha256 = "sha256-coldstart-1001",
                totalWords = 42000,
                localFilePath = "/offline/1001.epub",
                shelfGroup = "经典入门",
                cachedOffline = true
            ),
            LocalBookEntity(
                bookId = 1003L,
                title = "深度阅读与记忆科学",
                author = "周澄 · 认知实验室",
                format = "EPUB",
                fileSha256 = "sha256-coldstart-1003",
                totalWords = 54000,
                localFilePath = "/offline/1003.epub",
                shelfGroup = "认知科学",
                cachedOffline = true
            ),
            LocalBookEntity(
                bookId = 1004L,
                title = "宋词风物与江南书院",
                author = "沈清欢",
                format = "PDF",
                fileSha256 = "sha256-coldstart-1004",
                totalWords = 39000,
                localFilePath = null,
                shelfGroup = "人文艺术",
                cachedOffline = false
            )
        )
    }

    val bookProgressMap = remember {
        mutableStateMapOf(
            1002L to 45.0,
            1001L to 68.0,
            1003L to 24.0,
            1004L to 12.0
        )
    }

    val sampleCards = remember {
        listOf(
            LocalReviewCardEntity(
                cardId = 301L,
                annotationUuid = "ann-demo-01",
                bookTitle = "软件工程实践导论",
                frontPrompt = "跨端离线同步中为何使用 LWW + 冲突归档副本而非直接静默覆盖？",
                backAnswer = "防止弱网或设备时钟漂移造成用户高价值批注静默丢失，同时支持在冲突历史记录中一键对比恢复。",
                easinessFactor = 2.5,
                intervalDays = 3,
                repetitions = 2
            ),
            LocalReviewCardEntity(
                cardId = 302L,
                annotationUuid = "ann-demo-02",
                bookTitle = "深度阅读与记忆科学",
                frontPrompt = "SM-2 间隔重复算法在遗忘（评分 < 3）时为何保留原 EF 难度因子？",
                backAnswer = "避免单次偶发遗忘导致卡片陷入永久高频重复泥潭（Ease Hell），仅将间隔重置为 1 天并重新累积连胜。",
                easinessFactor = 2.36,
                intervalDays = 6,
                repetitions = 2
            ),
            LocalReviewCardEntity(
                cardId = 303L,
                annotationUuid = "ann-demo-03",
                bookTitle = "人类简史（导读公版）",
                frontPrompt = "认知革命的核心突破如何促成大规模跨血缘人类协作？",
                backAnswer = "通过虚构故事与共同信念构建跨个体的制度信任网络，使协作规模突破邓巴数（约 150 人）上限。",
                easinessFactor = 2.6,
                intervalDays = 1,
                repetitions = 1
            )
        )
    }

    val samplePosts = remember {
        listOf(
            ClubPostUi(
                id = 501L,
                author = "林知夏",
                bookTitle = "软件工程实践导论",
                progressPct = 30.0,
                content = "第三章讲的 Room 离线优先（Single Source of Truth）配合 WorkManager 指数退避补偿同步非常扎实，地铁弱网实测切章毫无卡顿。"
            ),
            ClubPostUi(
                id = 502L,
                author = "顾言蹊",
                bookTitle = "软件工程实践导论",
                progressPct = 42.0,
                content = "CFI 精准锚点定位比传统页码同步舒服太多了，手机调大字号后回到平板依然能定位到同一句话。"
            ),
            ClubPostUi(
                id = 503L,
                author = "周远航",
                bookTitle = "软件工程实践导论",
                progressPct = 80.0,
                content = "终章揭晓了 AI 伴读 RAG 防幻觉检索与配额原子回滚的完整状态机设计，尤其是引用溯源片段的校验很巧妙！"
            ),
            ClubPostUi(
                id = 504L,
                author = "苏晚晴",
                bookTitle = "软件工程实践导论",
                progressPct = 95.0,
                content = "全书读完打卡！附录里的混沌故障演练清单值得每个做多端同步的工程师收藏对照。"
            )
        )
    }

    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var activeBook by remember {
        mutableStateOf(sampleBooks.find { it.bookId == initialResumeBookId })
    }
    var pendingSyncCount by remember { mutableIntStateOf(0) }
    var reviewedCardCount by remember { mutableIntStateOf(0) }

    LaunchedEffect(initialResumeBookId) {
        if (initialResumeBookId > 0L) {
            sampleBooks.find { it.bookId == initialResumeBookId }?.let { activeBook = it }
        }
    }

    if (activeBook != null) {
        val current = activeBook!!
        val savedPct = bookProgressMap[current.bookId] ?: 10.0
        val initChapter = ((savedPct / 10.0).toInt()).coerceIn(1, 10)
        val paddedCh = initChapter.toString().padStart(2, '0')
        ReaderScreen(
            bookId = current.bookId,
            bookTitle = current.title,
            initialLocator = "epubcfi(/6/${initChapter * 2 + 2}[ch$paddedCh]!/4/2/1:0)",
            onProgressPersist = { _, pct, _ ->
                bookProgressMap[current.bookId] = pct
                pendingSyncCount += 1
                JoyReadWidgetProvider.updateWidgetState(
                    context = context,
                    bookId = current.bookId,
                    bookTitle = current.title,
                    progressPct = pct.toFloat()
                )
            },
            onBack = { activeBook = null }
        )
        return
    }

    val tabs = remember {
        listOf(
            NavTabSpec("书架", R.drawable.ic_nav_bookshelf),
            NavTabSpec("复习", R.drawable.ic_nav_review),
            NavTabSpec("共读", R.drawable.ic_nav_club),
            NavTabSpec("我的", R.drawable.ic_nav_profile)
        )
    }
    val remainingDueCards = (sampleCards.size - reviewedCardCount).coerceAtLeast(0)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            Column {
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
                )
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp
                ) {
                    tabs.forEachIndexed { idx, tab ->
                        val isSelected = selectedTab == idx
                        NavigationBarItem(
                            selected = isSelected,
                            onClick = { selectedTab = idx },
                            icon = {
                                if (idx == 1 && remainingDueCards > 0) {
                                    BadgedBox(
                                        badge = {
                                            Badge(
                                                containerColor = MaterialTheme.colorScheme.secondary,
                                                contentColor = MaterialTheme.colorScheme.onSecondary
                                            ) {
                                                Text(remainingDueCards.toString())
                                            }
                                        }
                                    ) {
                                        Icon(
                                            painter = painterResource(id = tab.iconRes),
                                            contentDescription = tab.label,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                } else {
                                    Icon(
                                        painter = painterResource(id = tab.iconRes),
                                        contentDescription = tab.label,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            },
                            label = {
                                Text(
                                    text = tab.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                    }
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (selectedTab) {
                0 -> BookshelfScreen(
                    books = sampleBooks,
                    onOpenBook = { activeBook = it },
                    progressByBookId = bookProgressMap
                )
                1 -> ReviewScreen(
                    dueCards = sampleCards,
                    onCardRated = { _, _, _ ->
                        pendingSyncCount += 1
                        reviewedCardCount = (reviewedCardCount + 1).coerceAtMost(sampleCards.size)
                    }
                )
                2 -> ClubScreen(
                    viewerProgressPct = bookProgressMap[1002L] ?: 45.0,
                    posts = samplePosts
                )
                else -> ProfileStatsScreen(
                    streakDays = 14,
                    freezeCards = 2,
                    emaCpm = 365,
                    pendingSyncCount = pendingSyncCount,
                    onManualSync = { pendingSyncCount = 0 }
                )
            }
        }
    }
}
