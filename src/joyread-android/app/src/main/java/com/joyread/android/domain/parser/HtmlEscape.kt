package com.joyread.android.domain.parser

/**
 * BUG-24：把纯文本安全地放进 HTML。
 *
 * 没有 HTML 的章节（TXT、剪藏正文）在 Kotlin 里拼成 `<h2>标题</h2><p>正文</p>`，
 * 原来直接字符串拼接，正文里的 `<`、`>`、`&` 会被 WebView 当成标签解析 ——
 * 轻则排版错乱，重则被注入脚本（渲染器开着 JavaScript）。
 */
object HtmlEscape {

    fun text(raw: String): String = raw
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")
}
