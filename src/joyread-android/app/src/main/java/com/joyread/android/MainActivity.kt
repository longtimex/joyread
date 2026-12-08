package com.joyread.android

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.joyread.android.data.local.LocalBookEntity
import com.joyread.android.data.local.LocalReviewCardEntity
import com.joyread.android.ui.bookshelf.BookshelfScreen
import com.joyread.android.ui.club.ClubPostUi
import com.joyread.android.ui.club.ClubScreen
import com.joyread.android.ui.reader.ReaderScreen
import com.joyread.android.ui.review.ReviewScreen
import com.joyread.android.ui.stats.ProfileStatsScreen
import com.joyread.android.ui.widget.JoyReadWidgetProvider

class MainActivity : ComponentActivity() {
    private val resumeBookIdState = mutableLongStateOf(-1L)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        resumeBookIdState.longValue = intent?.getLongExtra(JoyReadWidgetProvider.EXTRA_RESUME_BOOK_ID, -1L) ?: -1L
        setContent {
            MaterialTheme {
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

@Composable
fun JoyReadAppRoot(initialResumeBookId: Long = -1L) {
    val sampleBooks = remember {
        listOf(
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
                bookId = 1002L,
                title = "软件工程实践导论",
                author = "悦读云架构组",
                format = "EPUB",
                fileSha256 = "sha256-coldstart-1002",
                totalWords = 68000,
                localFilePath = "/offline/1002.epub",
                shelfGroup = "专业成长",
                cachedOffline = true
            )
        )
    }

    val sampleCards = remember {
        listOf(
            LocalReviewCardEntity(
                cardId = 301L,
                annotationUuid = "ann-demo-01",
                bookTitle = "软件工程实践导论",
                frontPrompt = "跨端离线同步中为何使用 LWW + 冲突归档副本而非直接静默覆盖？",
                backAnswer = "防止弱网或设备时钟漂移造成用户高价值批注静默丢失，同时允许在历史记录中一键恢复。"
            )
        )
    }

    val samplePosts = remember {
        listOf(
            ClubPostUi(501L, "林知夏", "软件工程实践导论", 30.0, "Room 离线优先 + WorkManager 补偿同步非常稳定。"),
            ClubPostUi(502L, "周远航", "软件工程实践导论", 80.0, "终章总结了 AI RAG 防幻觉检索与配额原子回滚的实现细节。")
        )
    }

    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var activeBook by remember {
        mutableStateOf(sampleBooks.find { it.bookId == initialResumeBookId })
    }
    var pendingSyncCount by remember { mutableIntStateOf(0) }

    LaunchedEffect(initialResumeBookId) {
        if (initialResumeBookId > 0L) {
            sampleBooks.find { it.bookId == initialResumeBookId }?.let { activeBook = it }
        }
    }

    if (activeBook != null) {
        val current = activeBook!!
        ReaderScreen(
            bookId = current.bookId,
            bookTitle = current.title,
            initialLocator = "epubcfi(/6/4[ch01]!/4/2/1:0)",
            onProgressPersist = { _, pct, _ ->
                pendingSyncCount += 1
                JoyReadWidgetProvider.updateWidgetState(context, current.bookId, current.title, pct.toFloat())
            },
            onBack = { activeBook = null }
        )
        return
    }

    val tabs = listOf("书架", "复习", "共读", "我的")
    Scaffold(
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { idx, title ->
                    NavigationBarItem(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        icon = { Text(title.take(1)) },
                        label = { Text(title) }
                    )
                }
            }
        }
    ) { padding ->
        Box(modifier = Modifier.padding(padding)) {
            when (selectedTab) {
                0 -> BookshelfScreen(books = sampleBooks, onOpenBook = { activeBook = it })
                1 -> ReviewScreen(dueCards = sampleCards, onCardRated = { _, _, _ -> pendingSyncCount += 1 })
                2 -> ClubScreen(viewerProgressPct = 45.0, posts = samplePosts)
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
