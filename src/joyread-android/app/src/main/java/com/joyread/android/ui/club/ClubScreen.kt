package com.joyread.android.ui.club

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

data class ClubPostUi(
    val id: Long,
    val author: String,
    val bookTitle: String,
    val progressPct: Double,
    val content: String
)

/**
 * Android 共读圈与进度防剧透保护界面（对应 FR-07-2）
 */
@Composable
fun ClubScreen(
    viewerProgressPct: Double,
    posts: List<ClubPostUi>
) {
    val unlockedMap = remember { mutableStateMapOf<Long, Boolean>() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("共读圈（防剧透守护）", style = MaterialTheme.typography.headlineSmall)
        Text("您的当前阅读进度：${"%.0f".format(viewerProgressPct)}%，超前书评将默认折叠。", style = MaterialTheme.typography.bodySmall)

        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(posts, key = { it.id }) { post ->
                val isSpoiler = post.progressPct > viewerProgressPct && unlockedMap[post.id] != true
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("${post.author} · 《${post.bookTitle}》 · 进度 ${post.progressPct.toInt()}%", style = MaterialTheme.typography.labelMedium)
                        if (isSpoiler) {
                            Text("该评论涉及后续章节内容，已开启防剧透保护。", style = MaterialTheme.typography.bodySmall)
                            Button(onClick = { unlockedMap[post.id] = true }) {
                                Text("确认解锁查看")
                            }
                        } else {
                            Text(post.content, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}
