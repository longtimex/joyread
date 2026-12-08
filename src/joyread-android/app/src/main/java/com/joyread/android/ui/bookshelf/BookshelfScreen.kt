package com.joyread.android.ui.bookshelf

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.joyread.android.data.local.LocalBookEntity

/**
 * Android 云书架界面（Material 3 增强版：最近在读聚焦卡片、即时本地检索、分组筛选与离线缓存标记）
 */
@Composable
fun BookshelfScreen(
    books: List<LocalBookEntity>,
    onOpenBook: (LocalBookEntity) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var selectedGroup by remember { mutableStateOf("全部") }
    val groups = remember(books) { listOf("全部") + books.map { it.shelfGroup }.distinct() }
    val effectiveGroup = if (selectedGroup in groups) selectedGroup else "全部"
    val filtered = remember(books, query, effectiveGroup) {
        books.filter { b ->
            val groupMatch = effectiveGroup == "全部" || b.shelfGroup == effectiveGroup
            val textMatch = query.isBlank() ||
                b.title.contains(query, ignoreCase = true) ||
                b.author.contains(query, ignoreCase = true)
            groupMatch && textMatch
        }
    }
    val recentBook = books.firstOrNull()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("我的云书架", style = MaterialTheme.typography.headlineSmall)

        // 最近在读一键续读聚焦卡片
        if (recentBook != null && query.isBlank()) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("最近在读 · 离线秒开", style = MaterialTheme.typography.labelSmall)
                        Text(recentBook.title, style = MaterialTheme.typography.titleMedium)
                        Text("${recentBook.author} · ${recentBook.format}", style = MaterialTheme.typography.bodySmall)
                    }
                    Button(onClick = { onOpenBook(recentBook) }) { Text("继续读") }
                }
            }
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text("快速筛选书名或作者...") }
        )

        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(groups) { g ->
                FilterChip(
                    selected = effectiveGroup == g,
                    onClick = { selectedGroup = g },
                    label = { Text(g) }
                )
            }
        }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(filtered, key = { it.bookId }) { book ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenBook(book) }
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = book.title,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = if (book.cachedOffline) "${book.format} · 离线可用" else "${book.format} · 云端",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        Text("${book.author} · 分组：${book.shelfGroup}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
