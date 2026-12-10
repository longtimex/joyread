package com.joyread.android.domain.parser

import com.joyread.android.data.local.ColdStartSeedData
import com.joyread.android.data.local.LocalBookChapterEntity
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipFile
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

    /** A4：单个 EPUB 条目上限，防止单章 XHTML 异常膨胀。 */
    private const val MAX_EPUB_ENTRY_BYTES = 16 * 1024 * 1024

    /** A4：整本 EPUB 累计正文字数上限（约 1200 万字），替代原来「最多 300 章」的粗暴截断。 */
    private const val MAX_EPUB_TOTAL_CHARS = 12_000_000

    /** A4：TXT 必须整篇解码，给一个明确上限而不是直接 OOM。 */
    private const val MAX_TXT_BYTES = 32 * 1024 * 1024

    /**
     * 章节数硬上限（安全阀，非常规截断）。
     *
     * 正常内容由 [MAX_EPUB_TOTAL_CHARS] 与单章切分控制，这里只防止极端畸形文件
     * 产生天量章节把数据库撑爆。原值 300 会把 300 章以后的内容静默丢弃，
     * 长篇网文（常见 1000+ 章）导入后只能读到前 300 章。
     */
    private const val MAX_CHAPTERS = 2000

    /** BUG-32：单张内嵌图片上限。 */
    private const val MAX_EPUB_IMAGE_BYTES = 8 * 1024 * 1024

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

    /** A4：流式计算文件 SHA-256，不必把整个文件读进内存。 */
    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        val sb = StringBuilder(64)
        for (b in digest.digest()) {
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

        val chapters = rawChapters.take(MAX_CHAPTERS).mapIndexed { idx, (chTitle, charOffset, body) ->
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
            val decodedRel = decodePercentPath(relPath)
            val baseName = decodedRel.substringAfterLast('/')
            val rawBytes = entries[relPath]
                ?: entries[decodedRel]
                ?: entries.entries.firstOrNull {
                    it.key.equals(relPath, ignoreCase = true) || it.key.equals(decodedRel, ignoreCase = true)
                }?.value
                ?: entries.entries.firstOrNull {
                    baseName.isNotBlank() && it.key.substringAfterLast('/').equals(baseName, ignoreCase = true)
                }?.value
                ?: continue

            val rawHtml = decodeSmartCharset(rawBytes)
            val bodyInner = Regex("<body\\b[^>]*>([\\s\\S]*?)</body>", RegexOption.IGNORE_CASE)
                .find(rawHtml)?.groupValues?.get(1) ?: rawHtml
            val sanitized = sanitizeHtml(bodyInner)
            val plainWithParas = htmlToParagraphPlainText(sanitized)
            if (plainWithParas.length < 8) continue

            val baseHeading = Regex("<h[1-3]\\b[^>]*>([\\s\\S]*?)</h[1-3]>", RegexOption.IGNORE_CASE)
                .find(sanitized)?.groupValues?.get(1)
                ?.let { ColdStartSeedData.stripHtmlTags(it) }
                ?.takeIf { it.isNotBlank() && it.length <= 48 }

            // 若单个 XHTML 章节超过 24000 字（常见于未分章合集 EPUB），按自然段自动切分防卡顿
            val paraChunks = splitLargeTextIntoSections(plainWithParas, maxSectionChars = 24000)
            for ((partIdx, chunkText) in paraChunks.withIndex()) {
                val idx = chapters.size + 1
                val heading = when {
                    baseHeading != null && paraChunks.size == 1 -> baseHeading
                    baseHeading != null -> "$baseHeading (${partIdx + 1})"
                    else -> "第 $idx 章"
                }
                val chunkHtml = if (paraChunks.size == 1) {
                    sanitized
                } else {
                    "<h2>${escapeHtml(heading)}</h2>" +
                        chunkText.split("\n").filter { it.isNotBlank() }.joinToString("") { "<p>${escapeHtml(it)}</p>" }
                }
                val padded = idx.toString().padStart(2, '0')
                val flatSummary = chunkText.replace("\n", " ").trim()
                val summary = flatSummary.take(96) + if (flatSummary.length > 96) "…" else ""
                chapters.add(
                    LocalBookChapterEntity(
                        bookId = bookId,
                        chapterIndex = idx,
                        title = heading,
                        startLocator = "epubcfi(/6/${idx * 2 + 2}[ch$padded]!/4/2/1:0)",
                        htmlContent = chunkHtml,
                        plainText = chunkText,
                        summaryText = summary,
                        wordCount = ColdStartSeedData.countEffectiveWords(chunkText)
                    )
                )
                if (chapters.size >= MAX_CHAPTERS) break
            }
            if (chapters.size >= MAX_CHAPTERS) break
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
     * A4：从**文件**解析 EPUB。
     *
     * 和 [parseEpub] 的区别：这里用 `java.util.zip.ZipFile` 随机访问，只读真正用到的条目
     * （container.xml、OPF、各章 XHTML），不再把整包解压成 `Map<String, ByteArray>`。
     * 100MB 的 EPUB 在 3GB 内存机型上导入不会再 OOM。
     *
     * 同时取消了原来的「最多 300 章」截断：章节本来就是按需单章加载的，
     * 网络小说动辄上千章，截断等于把后面的内容静默丢掉。
     * 用「累计正文字数」做真正的安全阀，防止病态文件把内存吃满。
     */
    fun parseEpubFile(
        bookId: Long,
        fallbackTitle: String,
        file: File,
        sha256: String = sha256Hex(file),
        /**
         * BUG-32：图片落盘回调。
         * 传入 (zip 内路径, 图片字节)，返回可直接放进 <img src> 的 URL；
         * 返回 null 表示这张图不处理（保留原始相对路径）。
         */
        imageSink: ((String, ByteArray) -> String?)? = null
    ): ParsedBookPayload {
        val chapters = mutableListOf<LocalBookChapterEntity>()
        var epubTitle = fallbackTitle
        var epubAuthor = "未知作者"

        ZipFile(file).use { zip ->
            fun readEntry(name: String, maxBytes: Int): ByteArray? {
                val entry = zip.getEntry(name) ?: return null
                if (entry.isDirectory) return null
                if (entry.size > maxBytes) throw IllegalArgumentException("EPUB 内单个文件超过安全阈值")
                return zip.getInputStream(entry).use { it.readBytes() }
            }

            // 1. 定位 OPF
            val containerXml = readEntry("META-INF/container.xml", 512 * 1024)
                ?.toString(StandardCharsets.UTF_8)
            val opfPath = containerXml?.let {
                Regex("""full-path\s*=\s*["']([^"']+\.opf)["']""", RegexOption.IGNORE_CASE)
                    .find(it)?.groupValues?.get(1)
            } ?: zip.entries().asSequence()
                .map { it.name }
                .firstOrNull { it.endsWith(".opf", ignoreCase = true) }

            // 2. 元数据与 spine 顺序
            val orderedHtmlPaths = mutableListOf<String>()
            if (opfPath != null) {
                val opfDir = opfPath.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
                val opfBytes = readEntry(opfPath, 4 * 1024 * 1024)
                if (opfBytes != null) {
                    parseOpfMetadataAndSpine(
                        opfXml = opfBytes.toString(StandardCharsets.UTF_8),
                        opfDir = opfDir,
                        onTitle = { if (it.isNotBlank()) epubTitle = it.trim() },
                        onAuthor = { if (it.isNotBlank()) epubAuthor = it.trim() },
                        outSpinePaths = orderedHtmlPaths
                    )
                }
            }

            if (orderedHtmlPaths.isEmpty()) {
                zip.entries().asSequence()
                    .map { it.name }
                    .filter {
                        it.endsWith(".xhtml", true) || it.endsWith(".html", true) || it.endsWith(".htm", true)
                    }
                    .filterNot { it.contains("nav", true) || it.contains("toc", true) }
                    .sorted()
                    .forEach { orderedHtmlPaths.add(it) }
            }

            // 3. 逐章读取（按需解压 + 累计上限）
            var totalBytes = 0
            var totalChars = 0
            for (relPath in orderedHtmlPaths) {
                if (totalChars >= MAX_EPUB_TOTAL_CHARS) break
                val rawBytes = try {
                    readEntry(relPath, MAX_EPUB_ENTRY_BYTES)
                } catch (_: Exception) {
                    null
                } ?: continue
                totalBytes += rawBytes.size
                if (totalBytes > MAX_EPUB_UNZIP_BYTES) {
                    throw IllegalArgumentException("EPUB 解压体积超出安全阈值")
                }

                val rawHtml = decodeSmartCharset(rawBytes)
                val bodyInner = Regex("<body\\b[^>]*>([\\s\\S]*?)</body>", RegexOption.IGNORE_CASE)
                    .find(rawHtml)?.groupValues?.get(1) ?: rawHtml
                // BUG-32：先把手绘封面那种「svg 包着 image」转成 <img>（否则会被消毒器整段删掉），
                // 再把相对路径的图片从压缩包里取出来落盘、改写成可访问的 URL
                val withCover = convertSvgImageToImg(bodyInner)
                val sanitized = sanitizeHtml(withCover)
                val rewritten = if (imageSink == null) {
                    sanitized
                } else {
                    rewriteImageSources(
                        html = sanitized,
                        chapterPath = relPath,
                        readEntry = { name, max -> readEntry(name, max) },
                        sink = imageSink
                    )
                }
                val plainWithParas = htmlToParagraphPlainText(rewritten)
                if (plainWithParas.length < 8 && !rewritten.contains("<img", ignoreCase = true)) continue

                val baseHeading = Regex("<h[1-3]\\b[^>]*>([\\s\\S]*?)</h[1-3]>", RegexOption.IGNORE_CASE)
                    .find(rewritten)?.groupValues?.get(1)
                    ?.let { ColdStartSeedData.stripHtmlTags(it) }
                    ?.takeIf { it.isNotBlank() && it.length <= 48 }

                val paraChunks = splitLargeTextIntoSections(plainWithParas, maxSectionChars = 24000)
                for ((partIdx, chunkText) in paraChunks.withIndex()) {
                    val idx = chapters.size + 1
                    val heading = when {
                        baseHeading != null && paraChunks.size == 1 -> baseHeading
                        baseHeading != null -> "$baseHeading (${partIdx + 1})"
                        else -> "第 $idx 章"
                    }
                    val chunkHtml = if (paraChunks.size == 1) {
                        rewritten
                    } else {
                        "<h2>${escapeHtml(heading)}</h2>" +
                            chunkText.split("\n").filter { it.isNotBlank() }
                                .joinToString("") { "<p>${escapeHtml(it)}</p>" }
                    }
                    val padded = idx.toString().padStart(2, '0')
                    val flatSummary = chunkText.replace("\n", " ").trim()
                    val summary = flatSummary.take(96) + if (flatSummary.length > 96) "…" else ""
                    chapters.add(
                        LocalBookChapterEntity(
                            bookId = bookId,
                            chapterIndex = idx,
                            title = heading,
                            startLocator = "epubcfi(/6/${idx * 2 + 2}[ch$padded]!/4/2/1:0)",
                            htmlContent = chunkHtml,
                            plainText = chunkText,
                            summaryText = summary,
                            wordCount = ColdStartSeedData.countEffectiveWords(chunkText)
                        )
                    )
                    totalChars += chunkText.length
                }
            }

            // 4. 极简结构兜底：单章可读
            if (chapters.isEmpty()) {
                val fallbackText = zip.entries().asSequence()
                    .map { it.name }
                    .filter { it.endsWith(".txt", true) || it.endsWith(".html", true) || it.endsWith(".xhtml", true) }
                    .firstOrNull()
                    ?.let { name -> readEntry(name, MAX_EPUB_ENTRY_BYTES) }
                    ?.let { ColdStartSeedData.stripHtmlTags(sanitizeHtml(decodeSmartCharset(it))) }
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
        }

        return ParsedBookPayload(
            title = epubTitle,
            author = epubAuthor,
            format = "EPUB",
            sha256 = sha256,
            totalWords = chapters.sumOf { it.wordCount },
            chapters = chapters
        )
    }

    /**
     * A4：从文件解析 TXT。
     * TXT 必须整篇解码才能做章节切分，所以设一个明确上限，超过就直说，
     * 而不是把上百 MB 读进内存然后 OOM。
     */
    fun parseTxtFile(
        bookId: Long,
        fallbackTitle: String,
        file: File,
        sha256: String = sha256Hex(file)
    ): ParsedBookPayload {
        if (file.length() > MAX_TXT_BYTES) {
            throw IllegalArgumentException("TXT 超过 ${MAX_TXT_BYTES / 1024 / 1024}MB，暂不支持导入")
        }
        val bytes = file.readBytes()
        val parsed = parseTxt(bookId, fallbackTitle, bytes)
        return parsed.copy(sha256 = sha256)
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
        return buildPdfChapters(bookId, fallbackTitle, pageCount, sha256Hex(bytes))
    }

    /** A4：PDF 不再需要把整个文件读进内存，魔数校验在导入流程里已经做过。 */
    fun buildPdfChapters(
        bookId: Long,
        fallbackTitle: String,
        pageCount: Int,
        sha256: String
    ): ParsedBookPayload {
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
            sha256 = sha256,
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
        val plain = htmlToParagraphPlainText(finalHtml)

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
        var metaTitle: String? = null
        var metaAuthor: String? = null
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
                        "title" -> metaTitle = parser.nextText()
                        "creator" -> metaAuthor = parser.nextText()
                        "item" -> {
                            val id = parser.getAttributeValue(null, "id")
                            val href = parser.getAttributeValue(null, "href")
                            val media = parser.getAttributeValue(null, "media-type").orEmpty()
                            if (!id.isNullOrBlank() && !href.isNullOrBlank() &&
                                (media.contains("html", true) || href.contains(".xhtml", true) || href.contains(".html", true) || href.contains(".htm", true))
                            ) {
                                val cleanHref = decodePercentPath(href.substringBefore('#'))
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

        // XmlPullParser 在部分环境（如 JVM 单元测试）或非标准 OPF 上不可用，
        // 这里用正则再兜一次元数据，避免书名/作者退化成「备用名」「未知作者」。
        val resolvedTitle = metaTitle ?: firstXmlTagText(opfXml, "title")
        val resolvedAuthor = metaAuthor ?: firstXmlTagText(opfXml, "creator")
        if (!resolvedTitle.isNullOrBlank()) onTitle(resolvedTitle)
        if (!resolvedAuthor.isNullOrBlank()) onAuthor(resolvedAuthor)
    }

    /** 从 XML 片段里取第一个指定标签的文本（标签可带命名空间前缀，如 dc:title）。 */
    private fun firstXmlTagText(xml: String, tagName: String): String? =
        Regex("<(?:[\\w.-]+:)?$tagName\\b[^>]*>([\\s\\S]*?)</(?:[\\w.-]+:)?$tagName>", RegexOption.IGNORE_CASE)
            .find(xml)
            ?.groupValues
            ?.get(1)
            ?.replace(Regex("<[^>]+>"), "")
            ?.trim()

    /**
     * BUG-32：很多 EPUB 的封面页是 `<svg><image xlink:href="cover.jpg"/></svg>`，
     * 消毒器会把整个 `<svg>` 段删掉，结果封面就没了。
     * 这里先把它换成普通的 `<img>`，后续流程就能正常保留并改写路径。
     */
    private val SVG_IMAGE_REGEX = Regex(
        """<svg\b[\s\S]*?<image\b[^>]*?(?:xlink:)?href\s*=\s*["']([^"']+)["'][\s\S]*?</svg>""",
        RegexOption.IGNORE_CASE
    )

    private fun convertSvgImageToImg(html: String): String =
        SVG_IMAGE_REGEX.replace(html) { match -> "<img src=\"${match.groupValues[1]}\"/>" }

    /**
     * BUG-32：把 `<img src="相对路径">` 换成 WebView 能访问的 URL。
     * 图片字节从压缩包里按需取出，交给 [sink] 落盘；取不到或超出上限就保持原样。
     */
    private fun rewriteImageSources(
        html: String,
        chapterPath: String,
        readEntry: (String, Int) -> ByteArray?,
        sink: (String, ByteArray) -> String?
    ): String {
        val imgRegex = Regex("""(<img\b[^>]*?\bsrc\s*=\s*)(["'])([^"']+)\2""", RegexOption.IGNORE_CASE)
        return imgRegex.replace(html) { match ->
            val prefix = match.groupValues[1]
            val quote = match.groupValues[2]
            val rawSrc = match.groupValues[3].trim()
            if (rawSrc.startsWith("http", true) || rawSrc.startsWith("data:", true) || rawSrc.isBlank()) {
                match.value
            } else {
                val dir = chapterPath.substringBeforeLast('/', "")
                val relative = decodePercentPath(rawSrc.substringBefore('#').substringBefore('?'))
                val resolved = normalizeZipPath(if (dir.isEmpty()) relative else "$dir/$relative")
                val bytes = readEntry(resolved, MAX_EPUB_IMAGE_BYTES)
                val url = bytes?.let { sink(resolved, it) }
                if (url == null) match.value else "$prefix$quote$url$quote"
            }
        }
    }

    private fun normalizeZipPath(path: String): String {        val parts = mutableListOf<String>()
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

    /**
     * 将 HTML 转换为保留段落换行的纯净文本（供原生排版模式与 TTS 逐段朗读使用）
     */
    fun htmlToParagraphPlainText(html: String): String {
        if (html.isBlank()) return ""
        val withBreaks = decodeNumericEntities(html)
            .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("</(p|div|h[1-6]|li|blockquote|section|article|tr)>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<[^>]+>"), "")
            .replace("&nbsp;", " ")
            .replace("&ldquo;", "“")
            .replace("&rdquo;", "”")
            .replace("&lsquo;", "‘")
            .replace("&rsquo;", "’")
            .replace("&mdash;", "——")
            .replace("&hellip;", "…")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&amp;", "&")
        return withBreaks.lines()
            .map { it.replace(Regex("[ \\t\\u00A0]+"), " ").trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }

    private fun splitLargeTextIntoSections(text: String, maxSectionChars: Int): List<String> {
        if (text.length <= maxSectionChars) return listOf(text)
        val result = mutableListOf<String>()
        val bucket = StringBuilder()
        for (line in text.lines()) {
            if (bucket.length + line.length > maxSectionChars && bucket.isNotEmpty()) {
                result.add(bucket.toString().trim())
                bucket.setLength(0)
            }
            if (bucket.isNotEmpty()) bucket.append('\n')
            bucket.append(line)
        }
        if (bucket.isNotEmpty()) result.add(bucket.toString().trim())
        return result.ifEmpty { listOf(text) }
    }

    private fun decodePercentPath(raw: String): String {
        if (!raw.contains('%')) return raw
        return try {
            URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8")
        } catch (_: Exception) {
            raw
        }
    }

    private fun escapeHtml(s: String): String =
        s.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
}
