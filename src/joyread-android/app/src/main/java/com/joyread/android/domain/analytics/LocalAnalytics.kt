package com.joyread.android.domain.analytics

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * D10：本地埋点。
 *
 * 刻意**不上报**任何服务器：
 * - 只在本机内存里保留最近 [MAX_EVENTS] 条事件，随「导出诊断日志」一起给到用户；
 * - 目的是回答「这个功能到底有没有人用」「卡在哪一步」这类问题，
 *   而不是做用户画像。真要接第三方统计时，替换 [sink] 即可，调用点不用动。
 */
object LocalAnalytics {

    private const val MAX_EVENTS = 300

    private val events = ArrayDeque<Entry>()
    private val timeFormat = SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA)

    data class Entry(val at: Long, val name: String, val detail: String)

    /** 事件出口，默认只在内存里攒着；接第三方时替换这里。 */
    var sink: (Entry) -> Unit = { entry ->
        synchronized(events) {
            if (events.size >= MAX_EVENTS) events.removeFirst()
            events.addLast(entry)
        }
    }

    fun log(name: String, vararg params: Pair<String, Any?>) {
        val detail = if (params.isEmpty()) {
            ""
        } else {
            params.joinToString(", ") { (k, v) -> "$k=$v" }
        }
        sink(Entry(System.currentTimeMillis(), name, detail))
    }

    fun snapshot(): List<Entry> = synchronized(events) { events.toList() }

    fun clear() = synchronized(events) { events.clear() }

    /** 导出为纯文本，附在诊断日志后面。 */
    fun exportText(): String {
        val list = snapshot()
        if (list.isEmpty()) return "（暂无本地事件记录）"
        return buildString {
            appendLine("本地事件记录（最近 ${list.size} 条，仅存于本机）")
            for (e in list) {
                append(timeFormat.format(Date(e.at)))
                append("  ")
                append(e.name)
                if (e.detail.isNotEmpty()) {
                    append("  ")
                    append(e.detail)
                }
                appendLine()
            }
        }
    }
}
