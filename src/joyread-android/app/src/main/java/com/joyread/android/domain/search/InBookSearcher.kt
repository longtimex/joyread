package com.joyread.android.domain.search

/**
 * Android 离线书内全章节检索引擎（支持忽略大小写匹配、命中次数统计与上下文高亮片段截取）
 */
object InBookSearcher {

    data class ChapterDoc(
        val chapterIndex: Int,
        val title: String,
        val locator: String,
        val content: String
    )

    data class SearchHit(
        val chapterIndex: Int,
        val title: String,
        val locator: String,
        val matchCount: Int,
        val snippet: String
    )

    fun search(chapters: List<ChapterDoc>, keyword: String): List<SearchHit> {
        val q = keyword.trim()
        if (q.isEmpty()) return emptyList()
        val lowerQ = q.lowercase()

        return chapters.mapNotNull { ch ->
            val lowerText = ch.content.lowercase()
            val firstIdx = lowerText.indexOf(lowerQ)
            if (firstIdx < 0) return@mapNotNull null

            var count = 0
            var cursor = 0
            while (true) {
                val found = lowerText.indexOf(lowerQ, cursor)
                if (found < 0) break
                count += 1
                cursor = found + lowerQ.length
            }

            val start = (firstIdx - 20).coerceAtLeast(0)
            val end = (firstIdx + q.length + 32).coerceAtMost(ch.content.length)
            val before = ch.content.substring(start, firstIdx)
            val matched = ch.content.substring(firstIdx, firstIdx + q.length)
            val after = ch.content.substring(firstIdx + q.length, end)
            val snippet = buildString {
                if (start > 0) append("…")
                append(before).append("【").append(matched).append("】").append(after)
                if (end < ch.content.length) append("…")
            }

            SearchHit(ch.chapterIndex, ch.title, ch.locator, count, snippet)
        }
    }
}
