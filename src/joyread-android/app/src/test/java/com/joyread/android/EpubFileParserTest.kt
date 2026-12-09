package com.joyread.android

import com.joyread.android.domain.parser.LocalBookImportParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * A4 回归：EPUB 改为「文件 + ZipFile 按需读取」之后，解析结果要和原来的字节数组路径一致。
 */
class EpubFileParserTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun buildEpub(chapterCount: Int): ByteArray = ByteArrayOutputStream().use { baos ->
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
            val manifest = StringBuilder()
            val spine = StringBuilder()
            for (i in 1..chapterCount) {
                val name = "Text/Chapter%20${i.toString().padStart(2, '0')}.xhtml"
                manifest.append("""<item id="c$i" href="$name" media-type="application/xhtml+xml"/>""")
                spine.append("""<itemref idref="c$i"/>""")
            }
            put(
                "OEBPS/content.opf",
                """
                <package version="2.0" xmlns="http://www.idpf.org/2007/opf">
                  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                    <dc:title>文件解析测试书</dc:title>
                    <dc:creator>测试作者</dc:creator>
                  </metadata>
                  <manifest>$manifest</manifest>
                  <spine>$spine</spine>
                </package>
                """.trimIndent()
            )
            for (i in 1..chapterCount) {
                val fileName = "Chapter ${i.toString().padStart(2, '0')}.xhtml"
                put(
                    "OEBPS/Text/$fileName",
                    "<html><body><h2>第 ${i} 章 标题</h2><p>第 $i 章的正文内容足够长，用来通过最短长度校验。</p></body></html>"
                )
            }
        }
        baos.toByteArray()
    }

    @Test
    fun `parse from file keeps metadata chapters and sha`() {
        val bytes = buildEpub(chapterCount = 3)
        val file = tempFolder.newFile("book.epub").apply { writeBytes(bytes) }

        val parsed = LocalBookImportParser.parseEpubFile(9001L, "备用名", file)

        assertEquals("文件解析测试书", parsed.title)
        assertEquals("测试作者", parsed.author)
        assertEquals("EPUB", parsed.format)
        assertEquals(3, parsed.chapters.size)
        assertTrue(parsed.chapters[0].plainText.contains("第 1 章的正文内容"))
        assertEquals(parsed.chapters.size, parsed.chapters.map { it.chapterIndex }.distinct().size)
        // SHA-256 必须按文件算，且与直接算字节数组一致
        assertEquals(LocalBookImportParser.sha256Hex(bytes), parsed.sha256)
    }

    /**
     * BUG-29：原来解析到第 300 章就 break，后面的内容静默丢失。
     * 现在按「累计字数」做安全阀，章节数不再被截断。
     */
    @Test
    fun `does not truncate at 300 chapters`() {
        val bytes = buildEpub(chapterCount = 320)
        val file = tempFolder.newFile("long.epub").apply { writeBytes(bytes) }

        val parsed = LocalBookImportParser.parseEpubFile(9002L, "备用名", file)

        assertEquals(320, parsed.chapters.size)
        assertFalse(parsed.chapters.any { it.chapterIndex > 320 })
    }

    @Test
    fun `missing file is reported instead of crashing`() {
        val missing = tempFolder.newFile("gone.epub").apply { delete() }
        var failed = false
        try {
            LocalBookImportParser.parseEpubFile(9003L, "备用名", missing)
        } catch (_: Exception) {
            failed = true
        }
        assertTrue("文件不存在时应当抛出异常而不是返回空书", failed)
    }
}
