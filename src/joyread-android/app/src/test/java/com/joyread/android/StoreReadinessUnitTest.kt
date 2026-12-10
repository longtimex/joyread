package com.joyread.android

import com.joyread.android.data.local.ColdStartSeedData
import com.joyread.android.data.local.LocalDailyStatEntity
import com.joyread.android.domain.parser.LocalBookImportParser
import com.joyread.android.ui.JoyReadViewModel
import com.joyread.android.ui.review.formatClozeText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 应用商店上架就绪性验证测试（AT-07 ~ AT-10）：
 * 校验下载首装零基线规律数据、多格式电子书解析与 XSS 消毒、挖空闪卡渲染、知识星图双链提取与连胜冰冻保护逻辑。
 */
class StoreReadinessUnitTest {

    @Test
    fun `AT-07 fresh download seed data strictly enforces clean zero reading baseline`() {
        assertEquals(0, ColdStartSeedData.INITIAL_STREAK_DAYS)
        assertEquals(0, ColdStartSeedData.INITIAL_TODAY_DURATION_SEC)
        assertEquals(300, ColdStartSeedData.INITIAL_AVG_READING_CPM)
        // 新安装不预发连胜保护卡，下个月起每月自动补 1 张
        assertEquals(0, ColdStartSeedData.INITIAL_STREAK_FREEZE_CARDS)
        assertEquals(30, ColdStartSeedData.INITIAL_DAILY_GOAL_MIN)

        val books = ColdStartSeedData.buildInitialBooks()
        assertTrue(books.isNotEmpty())
        for (book in books) {
            assertEquals("WANT", book.readStatus)
            assertEquals(0L, book.lastReadAt)
            assertEquals(0, book.rating)
            assertFalse(book.deleted)
        }

        val cards = ColdStartSeedData.buildInitialCards()
        assertTrue(cards.isNotEmpty())
        for (card in cards) {
            assertEquals(2.5, card.easinessFactor, 0.001)
            assertEquals(0, card.intervalDays)
            assertEquals(0, card.repetitions)
            assertEquals("NEW", card.status)
        }

        val badges = ColdStartSeedData.buildInitialBadges()
        assertEquals(6, badges.size)
        assertTrue(badges.all { !it.unlocked && it.unlockedAt == 0L })

        val today = LocalDate.of(2026, 12, 9)
        assertEquals(0, JoyReadViewModel.calculateStreakDays(emptyList(), today))
    }

    @Test
    fun `AT-08 txt smart parser and html xss sanitizer produce safe unified chapters`() {
        val rawTxt = """
            第1章 初识架构
            高内聚与低耦合是模块化系统设计的基石。
            第2章 离线同步
            本地数据库作为单一可信源保障断网零丢字。
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)

        val parsed = LocalBookImportParser.parseTxt(2001L, "架构笔记", rawTxt)
        assertEquals("TXT", parsed.format)
        assertEquals(2, parsed.chapters.size)
        assertTrue(parsed.chapters[0].startLocator.startsWith("txt:c=1:"))
        assertTrue(parsed.chapters[1].title.contains("第2章"))

        val dirtyHtml = """<p onclick="evil()">正文</p><script>alert(1)</script><a href="j&#97;vascript:alert(2)">链接</a>"""
        val cleanHtml = LocalBookImportParser.sanitizeHtml(dirtyHtml)
        assertFalse(cleanHtml.contains("<script", ignoreCase = true))
        assertFalse(cleanHtml.contains("onclick", ignoreCase = true))
        assertFalse(cleanHtml.contains("javascript:", ignoreCase = true))
        assertTrue(cleanHtml.contains("正文"))
    }

    @Test
    fun `AT-09 cloze flashcard masking and knowledge graph tag-wikilink extraction`() {
        val clozeRaw = "SM-2 通过动态更新 {{熟练度因子 EF}} 来调度间隔。"
        val masked = formatClozeText(clozeRaw, revealed = false)
        val revealed = formatClozeText(clozeRaw, revealed = true)

        assertFalse(masked.contains("熟练度因子"))
        assertTrue(masked.contains("[ ＿＿＿ ]"))
        assertTrue(revealed.contains("【熟练度因子 EF】"))

        val note = "深刻理解 #软件工程 与 #架构演进 中的 [[信息隐藏]] 及 [[领域事件总线]]"
        assertEquals(listOf("软件工程", "架构演进"), JoyReadViewModel.extractHashTags(note))
        assertEquals(listOf("信息隐藏", "领域事件总线"), JoyReadViewModel.extractWikiLinks(note))
    }

    @Test
    fun `AT-10 streak calculation honors freeze card protection and resets on unguarded gap`() {
        val today = LocalDate.of(2026, 12, 9)
        val statsWithFreeze = listOf(
            LocalDailyStatEntity(date = today.minusDays(2).toString(), durationSeconds = 1900, goalAchieved = true),
            LocalDailyStatEntity(date = today.minusDays(1).toString(), durationSeconds = 0, usedStreakFreeze = true),
            LocalDailyStatEntity(date = today.toString(), durationSeconds = 1850, goalAchieved = true)
        )
        // 保护日只衔接前后、不计天数：今天 + 前天达标 = 2 天
        assertEquals(2, JoyReadViewModel.calculateStreakDays(statsWithFreeze, today))

        // 没有任何达标记录、只用了保护卡，不能凭空产生连胜
        val freezeOnly = listOf(
            LocalDailyStatEntity(date = today.minusDays(1).toString(), durationSeconds = 0, usedStreakFreeze = true)
        )
        assertEquals(0, JoyReadViewModel.calculateStreakDays(freezeOnly, today))

        val statsWithBrokenGap = listOf(
            LocalDailyStatEntity(date = today.minusDays(3).toString(), durationSeconds = 2000, goalAchieved = true),
            LocalDailyStatEntity(date = today.minusDays(1).toString(), durationSeconds = 120, goalAchieved = false)
        )
        assertEquals(0, JoyReadViewModel.calculateStreakDays(statsWithBrokenGap, today))
    }

    @Test
    fun `AT-11 epub parser decodes url-encoded spine hrefs and preserves paragraph breaks`() {
        val epubBytes = ByteArrayOutputStream().use { baos ->
            ZipOutputStream(baos, StandardCharsets.UTF_8).use { zos ->
                fun put(name: String, text: String) {
                    zos.putNextEntry(ZipEntry(name))
                    zos.write(text.toByteArray(StandardCharsets.UTF_8))
                    zos.closeEntry()
                }
                put("mimetype", "application/epub+zip")
                put(
                    "META-INF/container.xml",
                    """<container version="1.0"><rootfiles><rootfile full-path="OEBPS/content.opf"/></rootfiles></container>"""
                )
                put(
                    "OEBPS/content.opf",
                    """
                    <package version="2.0" xmlns="http://www.idpf.org/2007/opf">
                      <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                        <dc:title>精排测试书</dc:title>
                        <dc:creator>测试作者</dc:creator>
                      </metadata>
                      <manifest>
                        <item id="c1" href="Text/Chapter%2001.xhtml" media-type="application/xhtml+xml"/>
                      </manifest>
                      <spine><itemref idref="c1"/></spine>
                    </package>
                    """.trimIndent()
                )
                put(
                    "OEBPS/Text/Chapter 01.xhtml",
                    """<html><body><h2>第一章 晨光</h2><p>第一段正文内容足够充实。</p><p>第二段保持独立换行。</p></body></html>"""
                )
            }
            baos.toByteArray()
        }

        val parsed = LocalBookImportParser.parseEpub(3001L, "备用名", epubBytes)
        assertEquals("精排测试书", parsed.title)
        assertEquals("测试作者", parsed.author)
        assertEquals(1, parsed.chapters.size)
        assertEquals("第一章 晨光", parsed.chapters[0].title)
        assertTrue(parsed.chapters[0].plainText.contains("第一段正文内容足够充实。\n第二段保持独立换行。"))
    }
}
