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
        val regex = Regex(Regex.escape(q), RegexOption.IGNORE_CASE)

        return chapters.mapNotNull { ch ->
            val matches = regex.findAll(ch.content).toList()
            if (matches.isEmpty()) return@mapNotNull null

            val first = matches.first()
            val firstStart = first.range.first
            val firstEnd = first.range.last + 1

            val start = (firstStart - 20).coerceAtLeast(0)
            val end = (firstEnd + 32).coerceAtMost(ch.content.length)
            val before = ch.content.substring(start, firstStart)
            val matched = ch.content.substring(firstStart, firstEnd)
            val after = ch.content.substring(firstEnd, end)
            val snippet = buildString {
                if (start > 0) append("…")
                append(before).append("【").append(matched).append("】").append(after)
                if (end < ch.content.length) append("…")
            }

            SearchHit(ch.chapterIndex, ch.title, ch.locator, matches.size, snippet)
        }
    }
}
