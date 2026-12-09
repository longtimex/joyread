package com.joyread.android.domain.parser

import com.joyread.android.data.local.ColdStartSeedData
import com.joyread.android.data.local.LocalBookChapterEntity
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipInputStream
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

/**
 * Android 本地多格式电子书解析与网页长文剪藏消毒引擎（对应 UC02 / UC11 / FR-02）
 * - 支持 EPUB（ZIP/OPF/Spine 顺序抽取 + 多轮 HTML XSS 白名单消毒）
 * - 支持 TXT（UTF-8 / GB18030 自动编码识别 + 中文章节标题正则切分 + txt:c=X:o=Y 统一锚点）
 * - 支持 PDF（%PDF- 魔数校验 + 原生 PdfRenderer 页码目录索引构建 + pdf:p=X:y=0.00 统一锚点）
 * - 支持网页长文剪藏（正文段落高密度抽取 + XSS 净化 + 自动分章入库“稍后阅读”）
 */
object LocalBookImportParser {

    private const val MAX_EPUB_UNZIP_BYTES = 60 * 1024 * 1024 // 防御 Zip Bomb 解压上限 60MB

    data class ParsedBookPayload(
        val title: String,
        val author: String,
        val format: String,
        val sha256: String,
        val totalWords: Int,
        val chapters: List<LocalBookChapterEntity>
    )

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val sb = StringBuilder(64)
        for (b in digest) {
            sb.append(String.format(Locale.ROOT, "%02x", b))
        }
        return sb.toString()
    }

    /**
     * 与后端 BookParserStrategy.sanitizeHtml 同源的多轮 HTML XSS 白名单消毒器
     */
    fun sanitizeHtml(rawHtml: String): String {
        if (rawHtml.isBlank()) return ""
        var clean = decodeNumericEntities(rawHtml)
        for (pass in 0 until 6) {
            val prev = clean
            clean = clean
                .replace(
                    Regex("<(script|iframe|object|embed|svg|math|style|form|head)\\b[^>]*>[\\s\\S]*?</\\1\\s*>", RegexOption.IGNORE_CASE),
                    ""
                )
                .replace(
                    Regex("</?(script|iframe|object|embed|svg|math|style|form|meta|link|base)\\b[^>]*>", RegexOption.IGNORE_CASE),
                    ""
                )
                .replace(
                    Regex("[\\s/]+on[a-z0-9_-]+\\s*=\\s*(?:\"[^\"]*\"|'[^']*'|[^\\s>]+)", RegexOption.IGNORE_CASE),
                    ""
                )
                .replace(Regex("j\\s*a\\s*v\\s*a\\s*s\\s*c\\s*r\\s*i\\s*p\\s*t\\s*:", RegexOption.IGNORE_CASE), "")
                .replace(Regex("v\\s*b\\s*s\\s*c\\s*r\\s*i\\s*p\\s*t\\s*:", RegexOption.IGNORE_CASE), "")
                .replace(Regex("data\\s*:\\s*text/html", RegexOption.IGNORE_CASE), "")
            if (clean == prev) break
        }
        return clean.trim()
    }

    private fun decodeNumericEntities(input: String): String {
        return input
            .replace(Regex("&#x([0-9a-fA-F]{1,6});?")) { m ->
                val code = m.groupValues[1].toIntOrNull(16) ?: return@replace ""
                if (code in 1..0x10FFFF) String(Character.toChars(code)) else ""
            }
            .replace(Regex("&#([0-9]{1,7});?")) { m ->
                val code = m.groupValues[1].toIntOrNull(10) ?: return@replace ""
                if (code in 1..0x10FFFF) String(Character.toChars(code)) else ""
            }
    }

    /**
     * 智能识别 UTF-8 / UTF-16 / GB18030 文本编码，彻底消除中文 TXT 乱码
     */
    fun decodeSmartCharset(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, StandardCharsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16BE)
        }
        return try {
            val strictUtf8 = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            strictUtf8.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: Exception) {
            try {
                String(bytes, Charset.forName("GB18030"))
            } catch (_: Exception) {
                String(bytes, StandardCharsets.UTF_8)
            }
        }
    }

    /**
     * 解析 TXT 电子书：按章节标题切分并生成统一锚点 txt:c={idx}:o={charOffset}
     */
    fun parseTxt(
        bookId: Long,
        fallbackTitle: String,
        bytes: ByteArray
    ): ParsedBookPayload {
        val rawText = decodeSmartCharset(bytes).replace("\r\n", "\n").replace('\r', '\n').trim()
        val sha = sha256Hex(bytes)
        val headingRegex = Regex(
            """^\s*(第[零一二三四五六七八九十百千万0-9]{1,7}[章节回卷集部篇][^\n]{0,36}|Chapter\s+\d+[^\n]{0,36}|序章[^\n]{0,20}|楔子[^\n]{0,20})\s*$""",
            setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE)
        )
        val matches = headingRegex.findAll(rawText).toList()
        val rawChapters = mutableListOf<Triple<String, Int, String>>() // title, offset, body

        if (matches.size >= 2) {
            if (matches.first().range.first > 80) {
                val preface = rawText.substring(0, matches.first().range.first).trim()
                if (preface.isNotEmpty()) {
                    rawChapters.add(Triple("引言 / 序篇", 0, preface))
                }
            }
            for (i in matches.indices) {
                val m = matches[i]
                val title = m.groupValues[1].trim()
                val startOffset = m.range.first
                val bodyStart = (m.range.last + 1).coerceAtMost(rawText.length)
                val bodyEnd = if (i + 1 < matches.size) matches[i + 1].range.first else rawText.length
                val body = rawText.substring(bodyStart, bodyEnd).trim()
                if (body.isNotEmpty() || title.isNotEmpty()) {
                    rawChapters.add(Triple(title, startOffset, body))
                }
            }
        } else {
            // 无显式章节标题时按约 3200 字自然段智能分页分节
            val paras = rawText.split(Regex("\n+")).map { it.trim() }.filter { it.isNotEmpty() }
            var bucket = StringBuilder()
            var offsetCursor = 0
            var bucketStartOffset = 0
            var secIdx = 1
            for (p in paras) {
                if (bucket.length + p.length > 3200 && bucket.isNotEmpty()) {
                    rawChapters.add(Triple("第 $secIdx 节", bucketStartOffset, bucket.toString()))
                    secIdx++
                    bucket = StringBuilder()
                    bucketStartOffset = offsetCursor
                }
                if (bucket.isNotEmpty()) bucket.append("\n")
                bucket.append(p)
                offsetCursor += p.length + 1
            }
            if (bucket.isNotEmpty() || rawChapters.isEmpty()) {
                rawChapters.add(
                    Triple(
                        if (secIdx == 1) fallbackTitle else "第 $secIdx 节",
                        bucketStartOffset,
                        bucket.toString().ifBlank { "（空文档）" }
                    )
                )
            }
        }

        val chapters = rawChapters.take(300).mapIndexed { idx, (chTitle, charOffset, body) ->
            val chapterIndex = idx + 1
            val htmlParas = body.split(Regex("\n+"))
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .joinToString("") { "<p>${escapeHtml(it)}</p>" }
            val html = """
                <span class="jr-ch-kicker">TXT EDITION · SECTION ${chapterIndex.toString().padStart(2, '0')}</span>
                <h2>${escapeHtml(chTitle)}</h2>
                $htmlParas
            """.trimIndent()
            val plain = body.replace(Regex("\\s+"), " ").trim()
            val summary = plain.take(96) + if (plain.length > 96) "…" else ""
            LocalBookChapterEntity(
                bookId = bookId,
                chapterIndex = chapterIndex,
                title = chTitle,
                startLocator = "txt:c=$chapterIndex:o=$charOffset",
                htmlContent = html,
                plainText = plain,
                summaryText = summary,
                wordCount = ColdStartSeedData.countEffectiveWords(plain)
            )
        }

        return ParsedBookPayload(
            title = fallbackTitle,
            author = "本地导入",
            format = "TXT",
            sha256 = sha,
            totalWords = chapters.sumOf { it.wordCount },
            chapters = chapters
        )
    }

    /**
     * 解析标准 EPUB 电子书（ZIP 容器 -> container.xml -> OPF 元数据与 Spine 顺序 -> XHTML 章节提取消毒）
     */
    fun parseEpub(
        bookId: Long,
        fallbackTitle: String,
        bytes: ByteArray
    ): ParsedBookPayload {
        val sha = sha256Hex(bytes)
        val entries = LinkedHashMap<String, ByteArray>()
        var totalUnzipped = 0

        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val normName = entry.name.replace('\\', '/').trimStart('/')
                if (!entry.isDirectory && !normName.contains("../")) {
                    val buf = zis.readBytes()
                    totalUnzipped += buf.size
                    if (totalUnzipped > MAX_EPUB_UNZIP_BYTES) {
                        throw IllegalArgumentException("EPUB 解压体积超出安全阈值")
                    }
                    entries[normName] = buf
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        // 1. 定位 OPF 文件
        val containerXml = entries["META-INF/container.xml"]?.toString(StandardCharsets.UTF_8)
        val opfPath = containerXml?.let {
            Regex("""full-path\s*=\s*["']([^"']+\.opf)["']""", RegexOption.IGNORE_CASE)
                .find(it)?.groupValues?.get(1)
        } ?: entries.keys.firstOrNull { it.endsWith(".opf", ignoreCase = true) }

        var epubTitle = fallbackTitle
        var epubAuthor = "未知作者"
        val orderedHtmlPaths = mutableListOf<String>()

        if (opfPath != null && entries.containsKey(opfPath)) {
            val opfDir = opfPath.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
            val opfText = entries[opfPath]!!.toString(StandardCharsets.UTF_8)
            parseOpfMetadataAndSpine(
                opfXml = opfText,
                opfDir = opfDir,
                onTitle = { if (it.isNotBlank()) epubTitle = it.trim() },
                onAuthor = { if (it.isNotBlank()) epubAuthor = it.trim() },
                outSpinePaths = orderedHtmlPaths
            )
        }

        if (orderedHtmlPaths.isEmpty()) {
            entries.keys
                .filter {
                    it.endsWith(".xhtml", ignoreCase = true) ||
                        it.endsWith(".html", ignoreCase = true) ||
                        it.endsWith(".htm", ignoreCase = true)
                }
                .filterNot { it.contains("nav", ignoreCase = true) || it.contains("toc", ignoreCase = true) }
                .sorted()
                .forEach { orderedHtmlPaths.add(it) }
        }

        val chapters = mutableListOf<LocalBookChapterEntity>()
        for (relPath in orderedHtmlPaths) {
            val rawBytes = entries[relPath] ?: entries.entries.firstOrNull {
                it.key.equals(relPath, ignoreCase = true)
            }?.value ?: continue

            val rawHtml = decodeSmartCharset(rawBytes)
            val bodyInner = Regex("<body\\b[^>]*>([\\s\\S]*?)</body>", RegexOption.IGNORE_CASE)
                .find(rawHtml)?.groupValues?.get(1) ?: rawHtml
            val sanitized = sanitizeHtml(bodyInner)
            val plain = ColdStartSeedData.stripHtmlTags(sanitized)
            if (plain.length < 12) continue

            val idx = chapters.size + 1
            val heading = Regex("<h[1-3]\\b[^>]*>([\\s\\S]*?)</h[1-3]>", RegexOption.IGNORE_CASE)
                .find(sanitized)?.groupValues?.get(1)
                ?.let { ColdStartSeedData.stripHtmlTags(it) }
                ?.takeIf { it.isNotBlank() && it.length <= 48 }
                ?: "第 $idx 章"

            val padded = idx.toString().padStart(2, '0')
            val summary = plain.take(96) + if (plain.length > 96) "…" else ""
            chapters.add(
                LocalBookChapterEntity(
                    bookId = bookId,
                    chapterIndex = idx,
                    title = heading,
                    startLocator = "epubcfi(/6/${idx * 2 + 2}[ch$padded]!/4/2/1:0)",
                    htmlContent = sanitized,
                    plainText = plain,
                    summaryText = summary,
                    wordCount = ColdStartSeedData.countEffectiveWords(plain)
                )
            )
            if (chapters.size >= 200) break
        }

        // 若该 EPUB 仅包含纯文本或极简结构，降级为单章可读卡片
        if (chapters.isEmpty()) {
            val fallbackText = entries.entries
                .firstOrNull { it.key.endsWith(".txt", true) || it.key.endsWith(".html", true) || it.key.endsWith(".xhtml", true) }
                ?.value?.let { ColdStartSeedData.stripHtmlTags(sanitizeHtml(decodeSmartCharset(it))) }
                ?.takeIf { it.isNotBlank() }
                ?: "《$epubTitle》已完成离线导入。"
            chapters.add(
                LocalBookChapterEntity(
                    bookId = bookId,
                    chapterIndex = 1,
                    title = "第 1 章 · 正文",
                    startLocator = "epubcfi(/6/4[ch01]!/4/2/1:0)",
                    htmlContent = "<h2>${escapeHtml(epubTitle)}</h2><p>${escapeHtml(fallbackText)}</p>",
                    plainText = fallbackText,
                    summaryText = fallbackText.take(96),
                    wordCount = ColdStartSeedData.countEffectiveWords(fallbackText)
                )
            )
        }

        return ParsedBookPayload(
            title = epubTitle,
            author = epubAuthor,
            format = "EPUB",
            sha256 = sha,
            totalWords = chapters.sumOf { it.wordCount },
            chapters = chapters
        )
    }

    /**
     * 构建 PDF 页级索引（配合 ReaderScreen 内置原生 PdfRenderer 高清位图渲染与 pdf:p=X:y=0.00 锚点）
     */
    fun buildPdfChapters(
        bookId: Long,
        fallbackTitle: String,
        bytes: ByteArray,
        pageCount: Int
    ): ParsedBookPayload {
        val header = bytes.take(8).toByteArray().toString(StandardCharsets.ISO_8859_1)
        require(header.contains("%PDF-")) { "无效的 PDF 文件头" }
        val sha = sha256Hex(bytes)
        val safePages = pageCount.coerceIn(1, 1000)
        val chapters = (1..safePages).map { pageNo ->
            LocalBookChapterEntity(
                bookId = bookId,
                chapterIndex = pageNo,
                title = "第 $pageNo 页",
                startLocator = "pdf:p=$pageNo:y=0.00",
                htmlContent = "<p>PDF 原版页面（第 $pageNo / $safePages 页）</p>",
                plainText = "$fallbackTitle 第 $pageNo 页",
                summaryText = "PDF 文档第 $pageNo 页原版版式视图",
                wordCount = 350
            )
        }
        return ParsedBookPayload(
            title = fallbackTitle,
            author = "PDF 文档",
            format = "PDF",
            sha256 = sha,
            totalWords = safePages * 350,
            chapters = chapters
        )
    }

    /**
     * 网页长文剪藏解析器（抽取正文高密度段落、去广告脚本与 XSS 净化，封装为标准章节结构）
     */
    fun parseClippedWebArticle(
        bookId: Long,
        url: String,
        rawHtmlOrText: String
    ): ParsedBookPayload {
        val raw = rawHtmlOrText.trim()
        val sha = sha256Hex("$url|$raw".toByteArray(StandardCharsets.UTF_8))

        val extractedTitle = Regex("<title\\b[^>]*>([\\s\\S]*?)</title>", RegexOption.IGNORE_CASE)
            .find(raw)?.groupValues?.get(1)?.let { ColdStartSeedData.stripHtmlTags(it).trim() }
            ?.takeIf { it.isNotBlank() }
            ?: Regex("<h1\\b[^>]*>([\\s\\S]*?)</h1>", RegexOption.IGNORE_CASE)
                .find(raw)?.groupValues?.get(1)?.let { ColdStartSeedData.stripHtmlTags(it).trim() }
                ?.takeIf { it.isNotBlank() }
            ?: extractDomainTitle(url)

        val strippedNoise = raw
            .replace(Regex("<(nav|footer|aside|noscript|header)\\b[^>]*>[\\s\\S]*?</\\1\\s*>", RegexOption.IGNORE_CASE), "")
        val articleFocus = Regex("<(article|main)\\b[^>]*>([\\s\\S]*?)</\\1\\s*>", RegexOption.IGNORE_CASE)
            .find(strippedNoise)?.groupValues?.get(2) ?: strippedNoise

        val sanitized = sanitizeHtml(articleFocus)
        val hasHtmlTags = Regex("<(p|h1|h2|h3|blockquote|li)\\b", RegexOption.IGNORE_CASE).containsMatchIn(sanitized)

        val bodyHtml = if (hasHtmlTags) {
            sanitized
        } else {
            val textBody = sanitized.ifBlank {
                "已从链接 $url 剪藏网页阅读快照。您可以在离线环境下自由划线、添加 #标签 批注或一键转化为 SM-2 记忆闪卡。"
            }
            textBody.split(Regex("\n+"))
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .joinToString("") { "<p>${escapeHtml(it)}</p>" }
        }

        val finalHtml = """
            <span class="jr-ch-kicker">WEB CLIPPER · READ LATER</span>
            <h2>${escapeHtml(extractedTitle)}</h2>
            <blockquote>来源链接：${escapeHtml(url)}</blockquote>
            $bodyHtml
        """.trimIndent()
        val plain = ColdStartSeedData.stripHtmlTags(finalHtml)

        val chapter = LocalBookChapterEntity(
            bookId = bookId,
            chapterIndex = 1,
            title = extractedTitle.take(40),
            startLocator = "epubcfi(/6/4[ch01]!/4/2/1:0)",
            htmlContent = finalHtml,
            plainText = plain,
            summaryText = plain.take(100),
            wordCount = ColdStartSeedData.countEffectiveWords(plain)
        )

        return ParsedBookPayload(
            title = extractedTitle.take(60),
            author = extractDomainHost(url),
            format = "EPUB",
            sha256 = sha,
            totalWords = chapter.wordCount,
            chapters = listOf(chapter)
        )
    }

    private fun parseOpfMetadataAndSpine(
        opfXml: String,
        opfDir: String,
        onTitle: (String) -> Unit,
        onAuthor: (String) -> Unit,
        outSpinePaths: MutableList<String>
    ) {
        try {
            val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }
            val parser = factory.newPullParser()
            parser.setInput(opfXml.reader())

            val manifest = LinkedHashMap<String, String>()
            val spineRefs = mutableListOf<String>()
            var event = parser.eventType

            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    when (parser.name.lowercase(Locale.ROOT)) {
                        "title" -> onTitle(parser.nextText())
                        "creator" -> onAuthor(parser.nextText())
                        "item" -> {
                            val id = parser.getAttributeValue(null, "id")
                            val href = parser.getAttributeValue(null, "href")
                            val media = parser.getAttributeValue(null, "media-type").orEmpty()
                            if (!id.isNullOrBlank() && !href.isNullOrBlank() &&
                                (media.contains("html", true) || href.endsWith(".xhtml", true) || href.endsWith(".html", true))
                            ) {
                                val cleanHref = href.substringBefore('#')
                                manifest[id] = normalizeZipPath(opfDir + cleanHref)
                            }
                        }
                        "itemref" -> {
                            val idref = parser.getAttributeValue(null, "idref")
                            if (!idref.isNullOrBlank()) spineRefs.add(idref)
                        }
                    }
                }
                event = parser.next()
            }

            for (ref in spineRefs) {
                manifest[ref]?.let { outSpinePaths.add(it) }
            }
        } catch (_: Exception) {
            // XML 非标准时自动回退至文件名排序扫描
        }
    }

    private fun normalizeZipPath(path: String): String {
        val parts = mutableListOf<String>()
        for (seg in path.replace('\\', '/').split('/')) {
            when {
                seg.isEmpty() || seg == "." -> Unit
                seg == ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                else -> parts.add(seg)
            }
        }
        return parts.joinToString("/")
    }

    private fun extractDomainHost(url: String): String =
        Regex("""https?://([^/:\s]+)""", RegexOption.IGNORE_CASE)
            .find(url)?.groupValues?.get(1) ?: "网页剪藏"

    private fun extractDomainTitle(url: String): String {
        val slug = url.substringAfterLast('/').substringBefore('?').substringBefore('#')
            .replace('-', ' ').replace('_', ' ').trim()
        return if (slug.length >= 3) "网页剪藏：$slug" else "网页长文剪藏 (${extractDomainHost(url)})"
    }

    private fun escapeHtml(s: String): String =
        s.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
}
