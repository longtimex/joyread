package com.joyread.android

import com.joyread.android.domain.parser.HtmlEscape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * BUG-24 回归：纯文本章节拼 HTML 前必须转义，
 * 否则正文里的 <、>、& 会被 WebView 当成标签解析，甚至被注入脚本。
 */
class HtmlEscapeTest {

    @Test
    fun `escapes tag delimiters so text cannot become markup`() {
        val raw = "<script>alert('x')</script>"
        val escaped = HtmlEscape.text(raw)

        assertFalse(escaped.contains("<script"))
        assertFalse(escaped.contains("</script"))
        assertEquals("&lt;script&gt;alert(&#39;x&#39;)&lt;/script&gt;", escaped)
    }

    @Test
    fun `escapes ampersand before other entities to avoid double decoding`() {
        // & 必须先转，否则 "&lt;" 会先变成 "&amp;lt;" 之外的东西
        assertEquals("&amp;lt;", HtmlEscape.text("&lt;"))
        assertEquals("A &amp; B", HtmlEscape.text("A & B"))
    }

    @Test
    fun `escapes quotes for attribute safety`() {
        assertEquals("&quot;引号&quot; 与 &#39;撇号&#39;", HtmlEscape.text("\"引号\" 与 '撇号'"))
    }

    @Test
    fun `plain chinese text is untouched`() {
        val text = "高内聚与低耦合是模块化系统设计的基石。"
        assertEquals(text, HtmlEscape.text(text))
    }
}
