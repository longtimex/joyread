package com.joyread.android.ui.bookshelf

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.joyread.android.R
import com.joyread.android.data.local.LocalAnnotationEntity
import com.joyread.android.data.local.LocalBookEntity
import com.joyread.android.data.local.LocalProgressEntity
import com.joyread.android.ui.theme.JoyReadDimens
import com.joyread.android.ui.theme.JoyReadPalette
import com.joyread.android.ui.theme.JoyReadAdaptive
import com.joyread.android.ui.theme.joyReadInputTextStyle

/**
 * Android 云书架全功能界面（对应 FR-02 / UC02 / UC11 / UX-01 / UX-02）
 * - 下载首装无虚构历史进度（未读书籍统一显示 0% 未读，顶部展示新书友 3 分钟公版试读引导卡）；
 * - 开始阅读后动态升级为真实阅读进度/跨端接力聚焦大卡；
 * - 完整支持本地导入（EPUB/PDF/TXT + SHA-256 秒传去重）、网页 URL 剪藏、全局聚合检索、
 *   阅读状态/书架分组双维筛选、置顶、5 星书评、30 天回收站与 5 秒撤销安全网。
 */
@Composable
fun BookshelfScreen(
    books: List<LocalBookEntity>,
    onOpenBook: (LocalBookEntity) -> Unit,
    progressEntities: Map<Long, LocalProgressEntity> = emptyMap(),
    deletedBooks: List<LocalBookEntity> = emptyList(),
    allAnnotations: List<LocalAnnotationEntity> = emptyList(),
    onImportLocalFile: () -> Unit = {},
    onClipWebUrl: (url: String, content: String) -> Unit = { _, _ -> },
    onTogglePin: (LocalBookEntity) -> Unit = {},
    onUpdateMeta: (LocalBookEntity, String, String, Int, String) -> Unit = { _, _, _, _, _ -> },
    onSoftDeleteBook: (LocalBookEntity) -> Unit = {},
    onRestoreDeletedBook: (LocalBookEntity) -> Unit = {},
    onPermanentDeleteBook: (LocalBookEntity) -> Unit = {},
    onImportBuiltInSamples: () -> Unit = {}
) {
    var query by remember { mutableStateOf("") }
    var selectedStatus by remember { mutableStateOf("ALL") }
    var selectedGroup by remember { mutableStateOf("全部") }
    var isGridMode by rememberSaveable { mutableStateOf(false) }
    // 网格列数随窗口宽度变化：手机 2 列，大屏 3–4 列
    val gridColumns = JoyReadAdaptive.shelfGridColumns()

    var showWebClipDialog by remember { mutableStateOf(false) }
    var showGlobalSearchDialog by remember { mutableStateOf(false) }
    var showRecycleBinDialog by remember { mutableStateOf(false) }
    var managingBook by remember { mutableStateOf<LocalBookEntity?>(null) }

    val groups = remember(books) { listOf("全部") + books.map { it.shelfGroup }.distinct() }
    val effectiveGroup = if (selectedGroup in groups) selectedGroup else "全部"

    val filtered = remember(books, query, selectedStatus, effectiveGroup) {
        books.filter { b ->
            val statusMatch = selectedStatus == "ALL" || b.readStatus.equals(selectedStatus, ignoreCase = true)
            val groupMatch = effectiveGroup == "全部" || b.shelfGroup == effectiveGroup
            val textMatch = query.isBlank() ||
                b.title.contains(query, ignoreCase = true) ||
                b.author.contains(query, ignoreCase = true) ||
                b.shortReview.contains(query, ignoreCase = true)
            statusMatch && groupMatch && textMatch
        }
    }

    // 真实最近在读书籍：仅当某本书确实产生过阅读记录（lastReadAt > 0 或存在进度实体）时才视为“在读”
    val activeReadingBook = remember(books, progressEntities) {
        books.filter { it.lastReadAt > 0L || progressEntities.containsKey(it.bookId) }
            .maxByOrNull { maxOf(it.lastReadAt, progressEntities[it.bookId]?.clientUpdatedAt ?: 0L) }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(JoyReadDimens.listItemSpacing)
    ) {
        // 1. 品牌书斋页眉 + 快捷操作栏（导入 / 剪藏 / 全局检索 / 回收站）
        item(key = "shelf_header") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(13.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(JoyReadPalette.PineDeep, JoyReadPalette.PinePrimary)
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_joyread_notif),
                                contentDescription = "悦读云",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Column {
                            Text(
                                text = "我的云书架",
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Text(
                                text = "藏书 ${books.size} 册 · 离线优先 · 跨端零漂移",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = JoyReadDimens.shapeChip,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(JoyReadDimens.borderHairline, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
                            modifier = Modifier
                                .height(38.dp)
                                .clip(JoyReadDimens.shapeChip)
                                .clickable { isGridMode = !isGridMode }
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 12.dp)
                            ) {
                                Text(
                                    text = if (isGridMode) "列表" else "书格",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            }
                        }
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(JoyReadDimens.borderHairline, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f))
                        ) {
                            IconButton(
                                onClick = { showGlobalSearchDialog = true },
                                modifier = Modifier.size(38.dp)
                            ) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_search),
                                    contentDescription = "全局聚合检索",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                        Surface(
                            shape = CircleShape,
                            color = if (deletedBooks.isNotEmpty()) {
                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.75f)
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                            border = BorderStroke(
                                JoyReadDimens.borderHairline,
                                if (deletedBooks.isNotEmpty()) {
                                    MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)
                                } else {
                                    MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)
                                }
                            )
                        ) {
                            IconButton(
                                onClick = { showRecycleBinDialog = true },
                                modifier = Modifier.size(38.dp)
                            ) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_delete),
                                    contentDescription = "回收站",
                                    tint = if (deletedBooks.isNotEmpty()) {
                                        MaterialTheme.colorScheme.secondary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                    }
                }

                // 双主操作按钮：等高对称 1:1 排布（导入 + 网页剪藏）
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = onImportLocalFile,
                        modifier = Modifier
                            .weight(1f)
                            .height(JoyReadDimens.buttonHeight),
                        shape = JoyReadDimens.shapeTile,
                        contentPadding = JoyReadDimens.buttonContentPadding
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_add),
                            contentDescription = "导入",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("导入", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }

                    OutlinedButton(
                        onClick = { showWebClipDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .height(JoyReadDimens.buttonHeight),
                        shape = JoyReadDimens.shapeTile,
                        contentPadding = JoyReadDimens.buttonContentPadding
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_link),
                            contentDescription = "网页剪藏",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("网页剪藏", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                // 书斋微型状态概览条（仅当书架非空时展示真实统计，零虚构数据）
                if (books.isNotEmpty()) {
                    val readingCnt = remember(books) { books.count { it.readStatus.equals("READING", true) } }
                    val finishedCnt = remember(books) { books.count { it.readStatus.equals("FINISHED", true) } }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ShelfMiniStatPill(
                            label = "在读",
                            value = "$readingCnt",
                            accent = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                            onClick = { selectedStatus = if (selectedStatus == "READING") "ALL" else "READING" }
                        )
                        ShelfMiniStatPill(
                            label = "已读完",
                            value = "$finishedCnt",
                            accent = JoyReadPalette.EmeraldOk,
                            modifier = Modifier.weight(1f),
                            onClick = { selectedStatus = if (selectedStatus == "FINISHED") "ALL" else "FINISHED" }
                        )
                        ShelfMiniStatPill(
                            label = "书摘批注",
                            value = "${allAnnotations.size}",
                            accent = JoyReadPalette.AmberGold,
                            modifier = Modifier.weight(1f),
                            onClick = { showGlobalSearchDialog = true }
                        )
                    }
                }
            }
        }

        // 2. 顶部聚焦大卡：若首次下载尚未阅读任何书籍，展示诚实的 0% 冷启动公版试读引导；阅读后展示真实续读/跨端接力大卡
        if (query.isBlank() && books.isNotEmpty()) {
            item(key = "hero_card") {
                if (activeReadingBook != null) {
                    val prog = progressEntities[activeReadingBook.bookId]
                    val pct = (prog?.progressPct ?: 0.0).coerceIn(0.0, 100.0)
                    val chapterLabel = prog?.chapterTitle ?: "第 1 章"
                    val isWebRelay = prog?.remoteDevicePlatform?.equals("WEB", true) == true
                    HeroContinueReadingCard(
                        book = activeReadingBook,
                        progressPct = pct,
                        subtitleTag = if (isWebRelay) {
                            "检测到 Web 端进度 · 跨端无缝接力（$chapterLabel）"
                        } else {
                            "最近在读 · $chapterLabel"
                        },
                        ctaText = "继续沉浸阅读 →",
                        onContinue = { onOpenBook(activeReadingBook) }
                    )
                } else {
                    val starter = books.first()
                    HeroContinueReadingCard(
                        book = starter,
                        progressPct = 0.0,
                        subtitleTag = "新书友冷启动 · 公版精排试读（当前进度 0%）",
                        ctaText = "开启首次阅读之旅 →",
                        onContinue = { onOpenBook(starter) }
                    )
                }
            }
        }

        // 3. 搜索框 + 阅读状态筛选 + 书架分组筛选
        item(key = "filters") {
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    leadingIcon = {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_search),
                            contentDescription = "筛选书架",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_close),
                                    contentDescription = "清除",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    },
                    placeholder = { Text("筛选书名、作者或短评...", style = MaterialTheme.typography.bodyMedium) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline
                    ),
                    textStyle = joyReadInputTextStyle()
                )

                val statusTabs = listOf(
                    "ALL" to "全部状态",
                    "WANT" to "未读",
                    "READING" to "在读",
                    "FINISHED" to "已读完",
                    "ARCHIVED" to "已归档"
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(statusTabs) { (code, label) ->
                        val selected = selectedStatus == code
                        FilterChip(
                            selected = selected,
                            onClick = { selectedStatus = code },
                            shape = RoundedCornerShape(20.dp),
                            label = { Text(label, style = MaterialTheme.typography.labelMedium) },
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

                if (groups.size > 2) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(groups) { groupName ->
                            val selected = effectiveGroup == groupName
                            FilterChip(
                                selected = selected,
                                onClick = { selectedGroup = groupName },
                                shape = RoundedCornerShape(20.dp),
                                label = { Text(groupName, style = MaterialTheme.typography.labelSmall) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    containerColor = MaterialTheme.colorScheme.surface
                                )
                            )
                        }
                    }
                }
            }
        }

        // 4. 藏书列表 / 2 列精品书格
        if (filtered.isEmpty()) {
            item(key = "empty_books") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = JoyReadDimens.shapeCard,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(JoyReadDimens.borderHairline, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
                    elevation = CardDefaults.cardElevation(defaultElevation = JoyReadDimens.cardElevation)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        EmptyBookshelfEmblem(
                            accent = MaterialTheme.colorScheme.primary,
                            warmAccent = MaterialTheme.colorScheme.secondary
                        )
                        Text(
                            text = if (books.isEmpty()) "书斋静候第一册好书" else "当前筛选下暂无书籍",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (books.isEmpty()) {
                                "点击上方「导入」添加本地 EPUB/PDF/TXT 藏书，或通过「网页剪藏」收藏精选长文"
                            } else {
                                "您可尝试清空筛选条件，或导入新的电子书与网页文章"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        if (books.isEmpty()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Button(
                                    onClick = onImportLocalFile,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(JoyReadDimens.buttonHeight),
                                    shape = JoyReadDimens.shapeChip,
                                    contentPadding = JoyReadDimens.buttonContentPadding
                                ) {
                                    Text("导入本地书", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = onImportBuiltInSamples,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(JoyReadDimens.buttonHeight),
                                    shape = JoyReadDimens.shapeChip,
                                    contentPadding = JoyReadDimens.buttonContentPadding
                                ) {
                                    Text("公版试读书", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        } else {
                            OutlinedButton(
                                onClick = {
                                    query = ""
                                    selectedStatus = "ALL"
                                    selectedGroup = "全部"
                                },
                                modifier = Modifier.height(JoyReadDimens.buttonHeight),
                                shape = JoyReadDimens.shapeChip,
                                contentPadding = JoyReadDimens.buttonContentPadding
                            ) {
                                Text("查看全部藏书", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        } else if (isGridMode) {
            val rows = filtered.chunked(gridColumns)
            items(rows, key = { row -> "grid_${row.first().bookId}" }) { rowBooks ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    rowBooks.forEach { book ->
                        val realPct = (progressEntities[book.bookId]?.progressPct ?: 0.0).coerceIn(0.0, 100.0)
                        ShelfBookGridCard(
                            book = book,
                            progressPct = realPct,
                            modifier = Modifier.weight(1f),
                            onClick = { onOpenBook(book) },
                            onManageClick = { managingBook = book }
                        )
                    }
                    // 最后一行不满时用占位补齐，保证每张书卡宽度一致、列对齐
                    repeat(gridColumns - rowBooks.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        } else {
            items(filtered, key = { it.bookId }) { book ->
                val realPct = (progressEntities[book.bookId]?.progressPct ?: 0.0).coerceIn(0.0, 100.0)
                ShelfBookCard(
                    book = book,
                    progressPct = realPct,
                    onClick = { onOpenBook(book) },
                    onManageClick = { managingBook = book }
                )
            }
        }
    }

    // ==================== 网页长文一键剪藏弹窗 ====================
    if (showWebClipDialog) {
        WebClipperModal(
            onDismiss = { showWebClipDialog = false },
            onSubmit = { url, content ->
                onClipWebUrl(url, content)
                showWebClipDialog = false
            }
        )
    }

    // ==================== 全局聚合检索弹窗（藏书 + 全量划线批注） ====================
    if (showGlobalSearchDialog) {
        GlobalAggregationSearchModal(
            books = books,
            annotations = allAnnotations,
            onOpenBook = {
                showGlobalSearchDialog = false
                onOpenBook(it)
            },
            onDismiss = { showGlobalSearchDialog = false }
        )
    }

    // ==================== 30 天回收站管理弹窗 ====================
    if (showRecycleBinDialog) {
        RecycleBinModal(
            deletedBooks = deletedBooks,
            onRestore = onRestoreDeletedBook,
            onPermanentDelete = onPermanentDeleteBook,
            onDismiss = { showRecycleBinDialog = false }
        )
    }

    // ==================== 书籍管理、置顶、分类、五星评分与软删弹窗 ====================
    managingBook?.let { target ->
        BookManageModal(
            book = target,
            onTogglePin = {
                onTogglePin(target)
                managingBook = null
            },
            onSaveMeta = { group, status, rating, review ->
                onUpdateMeta(target, group, status, rating, review)
                managingBook = null
            },
            onMoveToRecycleBin = {
                onSoftDeleteBook(target)
                managingBook = null
            },
            onDismiss = { managingBook = null }
        )
    }
}

@Composable
private fun HeroContinueReadingCard(
    book: LocalBookEntity,
    progressPct: Double,
    subtitleTag: String,
    ctaText: String,
    onContinue: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(elevation = 6.dp, shape = RoundedCornerShape(24.dp), ambientColor = JoyReadPalette.PineDeep, spotColor = JoyReadPalette.PineDeep)
            .clip(RoundedCornerShape(24.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        Color(0xFF063234),
                        Color(0xFF0D6862),
                        Color(0xFF13887D)
                    )
                )
            )
            .clickable { onContinue() }
    ) {
        // 细腻书斋氛围光晕纹理（纯矢量轻绘制，零位图内存开销）
        Canvas(modifier = Modifier.matchParentSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFFFBBF24).copy(alpha = 0.16f), Color.Transparent),
                    center = Offset(size.width * 0.92f, size.height * 0.14f),
                    radius = size.width * 0.48f
                ),
                radius = size.width * 0.48f,
                center = Offset(size.width * 0.92f, size.height * 0.14f)
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.05f),
                radius = size.height * 0.65f,
                center = Offset(size.width * 0.88f, size.height * 0.95f),
                style = Stroke(width = 1.5f)
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ProceduralBookCover(
                bookId = book.bookId,
                title = book.title,
                format = book.format,
                width = 72.dp,
                height = 100.dp
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    shape = JoyReadDimens.shapeChip,
                    color = Color.White.copy(alpha = 0.12f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFFBBF24))
                        )
                        Text(
                            text = subtitleTag,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFCCFBF1),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Text(
                    text = book.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = "${book.author} · 共 ${book.totalChapters} 章 · ${formatWordCount(book.totalWords)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.82f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                val animatedHeroProgress by animateFloatAsState(
                    targetValue = (progressPct / 100.0).toFloat().coerceIn(0f, 1f),
                    animationSpec = tween(420),
                    label = "heroProgress"
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LinearProgressIndicator(
                        progress = { animatedHeroProgress },
                        modifier = Modifier
                            .weight(1f)
                            .height(6.dp)
                            .clip(JoyReadDimens.shapeChip),
                        color = Color(0xFFFBBF24),
                        trackColor = Color.White.copy(alpha = 0.2f),
                        strokeCap = StrokeCap.Round
                    )
                    Text(
                        text = "${"%.0f".format(progressPct)}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFFFEF3C7),
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.height(2.dp))

                Button(
                    onClick = onContinue,
                    shape = JoyReadDimens.shapeChip,
                    contentPadding = JoyReadDimens.buttonContentPaddingCompact,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFFEF3C7),
                        contentColor = Color(0xFF06373A)
                    ),
                    modifier = Modifier.height(JoyReadDimens.buttonHeightCompact)
                ) {
                    Text(
                        text = ctaText,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun ShelfBookCard(
    book: LocalBookEntity,
    progressPct: Double,
    onClick: () -> Unit,
    onManageClick: () -> Unit
) {
    val isDark = isSystemInDarkTheme()
    val statusText = when (book.readStatus) {
        "READING" -> "在读"
        "FINISHED" -> "已读完"
        "ARCHIVED" -> "已归档"
        else -> "未读"
    }
    val offlineBg = if (book.cachedOffline) {
        if (isDark) JoyReadPalette.EmeraldDarkSoft else JoyReadPalette.EmeraldSoft
    } else {
        if (isDark) JoyReadPalette.SkyDarkSoft else JoyReadPalette.SkySoft
    }
    val offlineFg = if (book.cachedOffline) {
        if (isDark) Color(0xFF6EE7B7) else JoyReadPalette.EmeraldOk
    } else {
        if (isDark) Color(0xFF7DD3FC) else JoyReadPalette.SkyInfo
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() },
        shape = JoyReadDimens.shapeCard,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(JoyReadDimens.borderHairline, MaterialTheme.colorScheme.outline.copy(alpha = 0.72f)),
        elevation = CardDefaults.cardElevation(defaultElevation = JoyReadDimens.cardElevation)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ProceduralBookCover(
                bookId = book.bookId,
                title = book.title,
                format = book.format,
                width = 60.dp,
                height = 84.dp
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (book.pinned) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (isDark) JoyReadPalette.AmberDarkSoft else JoyReadPalette.AmberSoft
                        ) {
                            Text(
                                text = "置顶",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isDark) Color(0xFFFCD34D) else JoyReadPalette.AmberInk,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }

                    Text(
                        text = book.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    Surface(
                        shape = JoyReadDimens.shapeChip,
                        color = offlineBg
                    ) {
                        Text(
                            text = if (book.cachedOffline) "离线可读" else "云端",
                            style = MaterialTheme.typography.labelSmall,
                            color = offlineFg,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }

                val ratingStr = if (book.rating > 0) " · " + "★".repeat(book.rating) else ""
                Text(
                    text = "${book.author} · ${book.shelfGroup} · ${formatWordCount(book.totalWords)}$ratingStr",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (book.shortReview.isNotBlank()) {
                    Text(
                        text = "“${book.shortReview.trim()}”",
                        style = MaterialTheme.typography.bodySmall,
                        fontStyle = FontStyle.Italic,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LinearProgressIndicator(
                        progress = { (progressPct / 100.0).toFloat().coerceIn(0f, 1f) },
                        modifier = Modifier
                            .weight(1f)
                            .height(5.dp)
                            .clip(JoyReadDimens.shapeChip),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                        strokeCap = StrokeCap.Round
                    )
                    Text(
                        text = "$statusText ${"%.0f".format(progressPct)}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Surface(
                        shape = JoyReadDimens.shapeChip,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier
                            .clip(JoyReadDimens.shapeChip)
                            .clickable { onManageClick() }
                    ) {
                        Text(
                            text = "管理",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ShelfBookGridCard(
    book: LocalBookEntity,
    progressPct: Double,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onManageClick: () -> Unit
) {
    val isDark = isSystemInDarkTheme()
    Card(
        modifier = modifier.clickable { onClick() },
        shape = JoyReadDimens.shapeCard,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(JoyReadDimens.borderHairline, MaterialTheme.colorScheme.outline.copy(alpha = 0.72f)),
        elevation = CardDefaults.cardElevation(defaultElevation = JoyReadDimens.cardElevation)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                ProceduralBookCover(
                    bookId = book.bookId,
                    title = book.title,
                    format = book.format,
                    width = 88.dp,
                    height = 122.dp
                )
                if (book.pinned) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (isDark) JoyReadPalette.AmberDarkSoft else JoyReadPalette.AmberSoft,
                        modifier = Modifier.align(Alignment.TopStart)
                    ) {
                        Text(
                            text = "置顶",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isDark) Color(0xFFFCD34D) else JoyReadPalette.AmberInk,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = book.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = book.author,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LinearProgressIndicator(
                    progress = { (progressPct / 100.0).toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier
                        .weight(1f)
                        .height(4.dp)
                        .clip(JoyReadDimens.shapeChip),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    strokeCap = StrokeCap.Round
                )
                Text(
                    text = "${"%.0f".format(progressPct)}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "···",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onManageClick() }
                        .padding(horizontal = 4.dp, vertical = 1.dp)
                )
            }
        }
    }
}

@Composable
private fun ShelfMiniStatPill(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable { onClick() },
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(JoyReadDimens.borderHairline, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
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
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun EmptyBookshelfEmblem(
    accent: Color,
    warmAccent: Color
) {
    Canvas(modifier = Modifier.size(64.dp)) {
        val w = size.width
        val h = size.height
        // 柔和底光环
        drawCircle(
            color = accent.copy(alpha = 0.1f),
            radius = w * 0.44f,
            center = Offset(w * 0.5f, h * 0.54f)
        )
        // 展卷书页左翼
        val leftPage = Path().apply {
            moveTo(w * 0.5f, h * 0.42f)
            quadraticTo(w * 0.34f, h * 0.34f, w * 0.16f, h * 0.40f)
            lineTo(w * 0.16f, h * 0.72f)
            quadraticTo(w * 0.34f, h * 0.66f, w * 0.5f, h * 0.74f)
            close()
        }
        // 展卷书页右翼
        val rightPage = Path().apply {
            moveTo(w * 0.5f, h * 0.42f)
            quadraticTo(w * 0.66f, h * 0.34f, w * 0.84f, h * 0.40f)
            lineTo(w * 0.84f, h * 0.72f)
            quadraticTo(w * 0.66f, h * 0.66f, w * 0.5f, h * 0.74f)
            close()
        }
        drawPath(leftPage, color = accent.copy(alpha = 0.18f))
        drawPath(rightPage, color = accent.copy(alpha = 0.12f))
        drawPath(leftPage, color = accent, style = Stroke(width = 3.2f, cap = StrokeCap.Round))
        drawPath(rightPage, color = accent, style = Stroke(width = 3.2f, cap = StrokeCap.Round))
        // 书脊上方的星芒
        val starY = h * 0.24f
        drawLine(warmAccent, Offset(w * 0.5f, starY - 8f), Offset(w * 0.5f, starY + 8f), strokeWidth = 2.8f, cap = StrokeCap.Round)
        drawLine(warmAccent, Offset(w * 0.5f - 8f, starY), Offset(w * 0.5f + 8f, starY), strokeWidth = 2.8f, cap = StrokeCap.Round)
    }
}

@Composable
private fun WebClipperModal(
    onDismiss: () -> Unit,
    onSubmit: (url: String, content: String) -> Unit
) {
    var url by remember { mutableStateOf("") }
    var manualText by remember { mutableStateOf("") }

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
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_link),
                            contentDescription = "网页剪藏",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    Column {
                        Text("网页与技术长文剪藏", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = "自动净化广告脚本并入库至「稍后阅读」",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Text(
                    text = "粘贴公开博客或长文链接（也支持从系统浏览器“分享”直接发送至悦读云）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    label = { Text("文章网址 URL") },
                    placeholder = { Text("https://example.com/article") },
                    textStyle = joyReadInputTextStyle()
                )
                OutlinedTextField(
                    value = manualText,
                    onValueChange = { manualText = it },
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    label = { Text("可选：粘贴正文或离线摘要（留空则自动抓取网页）") },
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
                        shape = JoyReadDimens.shapeChip,
                        contentPadding = JoyReadDimens.buttonContentPadding
                    ) {
                        Text("取消", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Button(
                        onClick = { onSubmit(url, manualText) },
                        modifier = Modifier
                            .weight(1.35f)
                            .height(JoyReadDimens.buttonHeight),
                        shape = JoyReadDimens.shapeChip,
                        contentPadding = JoyReadDimens.buttonContentPadding
                    ) {
                        Text("净化并入库", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun GlobalAggregationSearchModal(
    books: List<LocalBookEntity>,
    annotations: List<LocalAnnotationEntity>,
    onOpenBook: (LocalBookEntity) -> Unit,
    onDismiss: () -> Unit
) {
    var keyword by remember { mutableStateOf("") }
    val booksMap = remember(books) { books.associateBy { it.bookId } }

    val matchedBooks = remember(books, keyword) {
        val q = keyword.trim()
        if (q.isEmpty()) emptyList()
        else books.filter { it.title.contains(q, true) || it.author.contains(q, true) }
    }
    val matchedNotes = remember(annotations, keyword) {
        val q = keyword.trim()
        if (q.isEmpty()) emptyList()
        else annotations.filter { it.quoteText.contains(q, true) || it.noteContent.contains(q, true) }
    }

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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("全局聚合检索", style = MaterialTheme.typography.titleLarge)
                    IconButton(onClick = onDismiss) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_close),
                            contentDescription = "关闭",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                OutlinedTextField(
                    value = keyword,
                    onValueChange = { keyword = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    placeholder = { Text("跨书检索书名、作者、划线书摘或 #标签...") },
                    textStyle = joyReadInputTextStyle()
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 320.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (keyword.isBlank()) {
                        Text(
                            text = "输入任意关键词即可同时检索全部本地藏书与跨书划线批注。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else if (matchedBooks.isEmpty() && matchedNotes.isEmpty()) {
                        Text(
                            text = "未找到包含“$keyword”的藏书或笔记。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        if (matchedBooks.isNotEmpty()) {
                            Text("匹配藏书 (${matchedBooks.size})", style = MaterialTheme.typography.labelMedium)
                            matchedBooks.forEach { b ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onOpenBook(b) }
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Text("《${b.title}》", style = MaterialTheme.typography.titleSmall)
                                        Text("${b.author} · ${b.shelfGroup}", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                        if (matchedNotes.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text("匹配书摘与批注 (${matchedNotes.size})", style = MaterialTheme.typography.labelMedium)
                            matchedNotes.forEach { n ->
                                val b = booksMap[n.bookId]
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { if (b != null) onOpenBook(b) }
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Text(
                                            text = "《${b?.title ?: "书籍"}》第 ${n.chapterIndex} 章",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        if (n.quoteText.isNotBlank()) {
                                            Text("“${n.quoteText}”", style = MaterialTheme.typography.bodySmall, maxLines = 2)
                                        }
                                        if (n.noteContent.isNotBlank()) {
                                            Text("批注：${n.noteContent}", style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecycleBinModal(
    deletedBooks: List<LocalBookEntity>,
    onRestore: (LocalBookEntity) -> Unit,
    onPermanentDelete: (LocalBookEntity) -> Unit,
    onDismiss: () -> Unit
) {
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("书架回收站（30 天保留）", style = MaterialTheme.typography.titleLarge)
                    IconButton(onClick = onDismiss) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_close),
                            contentDescription = "关闭",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                if (deletedBooks.isEmpty()) {
                    Text(
                        text = "回收站为空。误删的书籍可在此一键无损恢复（保留全部历史划线批注）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 300.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        deletedBooks.forEach { b ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(b.title, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                                        Text(b.author, style = MaterialTheme.typography.bodySmall)
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        TextButton(onClick = { onRestore(b) }) { Text("恢复", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                        TextButton(onClick = { onPermanentDelete(b) }) {
                                            Text("彻底删除", color = MaterialTheme.colorScheme.error, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BookManageModal(
    book: LocalBookEntity,
    onTogglePin: () -> Unit,
    onSaveMeta: (group: String, status: String, rating: Int, review: String) -> Unit,
    onMoveToRecycleBin: () -> Unit,
    onDismiss: () -> Unit
) {
    var group by remember(book) { mutableStateOf(book.shelfGroup) }
    var status by remember(book) { mutableStateOf(book.readStatus) }
    var rating by remember(book) { mutableIntStateOf(book.rating) }
    var shortReview by remember(book) { mutableStateOf(book.shortReview) }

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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ProceduralBookCover(
                        bookId = book.bookId,
                        title = book.title,
                        format = book.format,
                        width = 46.dp,
                        height = 64.dp
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = book.title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${book.author} · ${book.format} · ${formatWordCount(book.totalWords)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(
                        onClick = onTogglePin,
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = JoyReadDimens.buttonContentPaddingCompact,
                        modifier = Modifier.height(JoyReadDimens.buttonHeightCompact)
                    ) {
                        Text(if (book.pinned) "已置顶" else "置顶", style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                Text("阅读状态", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(listOf("WANT" to "未读", "READING" to "在读", "FINISHED" to "已读完", "ARCHIVED" to "归档")) { (code, label) ->
                        FilterChip(
                            selected = status == code,
                            onClick = { status = code },
                            shape = RoundedCornerShape(999.dp),
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                            )
                        )
                    }
                }

                OutlinedTextField(
                    value = group,
                    onValueChange = { group = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    label = { Text("书架分类组名") },
                    textStyle = joyReadInputTextStyle()
                )

                val ratingLabel = when (rating) {
                    1 -> "1 星 · 浅尝"
                    2 -> "2 星 · 尚可"
                    3 -> "3 星 · 推荐"
                    4 -> "4 星 · 佳作"
                    5 -> "5 星 · 典藏力荐"
                    else -> "未评分"
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("个人星级评价", style = MaterialTheme.typography.labelMedium)
                    Text(
                        text = ratingLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (rating > 0) JoyReadPalette.AmberGold else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (1..5).forEach { star ->
                        Text(
                            text = if (star <= rating) "★" else "☆",
                            fontSize = 26.sp,
                            color = if (star <= rating) JoyReadPalette.AmberGold else MaterialTheme.colorScheme.outline,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { rating = if (rating == star) 0 else star }
                                .padding(horizontal = 2.dp)
                        )
                    }
                }

                OutlinedTextField(
                    value = shortReview,
                    onValueChange = { shortReview = it },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    label = { Text("一句话读后短评") },
                    textStyle = joyReadInputTextStyle()
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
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
                            shape = JoyReadDimens.shapeChip,
                            contentPadding = JoyReadDimens.buttonContentPadding
                        ) {
                            Text("取消", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Button(
                            onClick = { onSaveMeta(group, status, rating, shortReview) },
                            modifier = Modifier
                                .weight(1.25f)
                                .height(JoyReadDimens.buttonHeight),
                            shape = JoyReadDimens.shapeChip,
                            contentPadding = JoyReadDimens.buttonContentPadding
                        ) {
                            Text("保存修改", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    TextButton(
                        onClick = onMoveToRecycleBin,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(36.dp),
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Text("移入回收站（30 天内可恢复）", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

private fun formatWordCount(words: Int): String =
    if (words >= 1000) "${"%.1f".format(words / 1000.0)}k 字" else "$words 字"

/**
 * 程序化精装图书封面组件（含立体投影、仿真书脊压痕高光、右侧象牙纸页切口厚度、烫金装饰线与格式角标）
 */
@Composable
fun ProceduralBookCover(
    bookId: Long,
    title: String,
    format: String,
    width: Dp,
    height: Dp
) {
    val cover = JoyReadPalette.coverFor(bookId)
    val coverShape = RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp, topEnd = 10.dp, bottomEnd = 10.dp)
    Box(
        modifier = Modifier
            .width(width)
            .height(height)
            .shadow(elevation = 4.dp, shape = coverShape, ambientColor = Color.Black.copy(alpha = 0.25f))
            .clip(coverShape)
            .background(JoyReadPalette.PageBlockCream)
    ) {
        // 右侧逼真书口纸页厚度切面（3dp）
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(3.dp)
                .align(Alignment.CenterEnd)
                .background(
                    Brush.horizontalGradient(
                        listOf(JoyReadPalette.PageBlockEdge, JoyReadPalette.PageBlockCream, JoyReadPalette.PageBlockEdge)
                    )
                )
        )

        // 主精装硬壳封面
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(end = 3.dp)
                .clip(RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp, topEnd = 8.dp, bottomEnd = 8.dp))
                .background(
                    Brush.verticalGradient(
                        colors = listOf(cover.topColor, cover.bottomColor)
                    )
                )
        ) {
            // 书脊沟槽压痕 + 高光带
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(8.dp)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.34f),
                                Color.White.copy(alpha = 0.16f),
                                Color.Black.copy(alpha = 0.18f),
                                Color.Transparent
                            )
                        )
                    )
            )

            // 精致内框烫金细线
            Canvas(modifier = Modifier.fillMaxSize()) {
                val inset = 5.dp.toPx()
                drawRect(
                    color = cover.accentColor.copy(alpha = 0.24f),
                    topLeft = Offset(inset + 4.dp.toPx(), inset),
                    size = androidx.compose.ui.geometry.Size(
                        (size.width - inset * 2 - 4.dp.toPx()).coerceAtLeast(1f),
                        (size.height - inset * 2).coerceAtLeast(1f)
                    ),
                    style = Stroke(width = 0.8.dp.toPx())
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 11.dp, end = 7.dp, top = 8.dp, bottom = 7.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .width(14.dp)
                            .height(1.8.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(cover.accentColor)
                    )
                    Box(
                        modifier = Modifier
                            .size(3.dp)
                            .clip(CircleShape)
                            .background(cover.accentColor.copy(alpha = 0.85f))
                    )
                }

                Text(
                    text = title.replace("（", "\n（"),
                    color = Color.White,
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Bold,
                    fontSize = if (width >= 80.dp) 12.sp else 10.sp,
                    lineHeight = if (width >= 80.dp) 16.sp else 13.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )

                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = Color.Black.copy(alpha = 0.24f)
                ) {
                    Text(
                        text = format.uppercase(),
                        color = cover.accentColor,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                    )
                }
            }
        }
    }
}
