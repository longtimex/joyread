package com.joyread.android.domain.share

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 客户端本地零算力 4 套模板高清书摘金句卡片渲染器（对应创新点三 & SDS 图 3.2.8）
 */
enum class QuoteCardTemplate(
    val label: String,
    val bgStart: Int,
    val bgEnd: Int,
    val cardBg: Int,
    val primaryText: Int,
    val secondaryText: Int,
    val accentColor: Int
) {
    PAPER(
        label = "宣纸雅韵",
        bgStart = 0xFFF5F1E6.toInt(),
        bgEnd = 0xFFEAE2D0.toInt(),
        cardBg = 0xFFFFFDF8.toInt(),
        primaryText = 0xFF231D18.toInt(),
        secondaryText = 0xFF6B5E52.toInt(),
        accentColor = 0xFF0F766E.toInt()
    ),
    EMERALD(
        label = "松石墨翠",
        bgStart = 0xFF062E31.toInt(),
        bgEnd = 0xFF0F766E.toInt(),
        cardBg = 0xFF0A4342.toInt(),
        primaryText = 0xFFF8FAFC.toInt(),
        secondaryText = 0xFF99F6E4.toInt(),
        accentColor = 0xFFFBBF24.toInt()
    ),
    MIDNIGHT(
        label = "暗夜星河",
        bgStart = 0xFF0B1320.toInt(),
        bgEnd = 0xFF1E293B.toInt(),
        cardBg = 0xFF152234.toInt(),
        primaryText = 0xFFF1F5F9.toInt(),
        secondaryText = 0xFF94A3B8.toInt(),
        accentColor = 0xFF38BDF8.toInt()
    ),
    SEPIA(
        label = "古典羊皮",
        bgStart = 0xFFEEDFC0.toInt(),
        bgEnd = 0xFFDFC99E.toInt(),
        cardBg = 0xFFF8EED8.toInt(),
        primaryText = 0xFF3B2F23.toInt(),
        secondaryText = 0xFF78614A.toInt(),
        accentColor = 0xFFB45309.toInt()
    )
}

object QuoteCardGenerator {

    fun renderBitmap(
        quoteText: String,
        noteText: String,
        bookTitle: String,
        author: String,
        template: QuoteCardTemplate
    ): Bitmap {
        val width = 1080
        val height = 1360
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // 1. 外层渐变画布背景 + 顶部柔光晕染
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, width.toFloat(), height.toFloat(),
                template.bgStart, template.bgEnd, Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                width * 0.85f, height * 0.12f, width * 0.65f,
                (template.accentColor and 0x00FFFFFF) or 0x24000000,
                0x00000000,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), glowPaint)

        // 2. 内层藏书票纸卡片（含多层柔和投影与古典双线内框）
        val cardRect = RectF(72f, 84f, width - 72f, height - 84f)
        for (layer in 3 downTo 1) {
            val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF000000.toInt()
                alpha = 14 - layer * 3
            }
            val spread = layer * 6f
            canvas.drawRoundRect(
                RectF(
                    cardRect.left - spread * 0.4f,
                    cardRect.top + spread * 1.1f,
                    cardRect.right + spread * 0.4f,
                    cardRect.bottom + spread * 1.4f
                ),
                46f, 46f, shadowPaint
            )
        }

        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = template.cardBg
        }
        canvas.drawRoundRect(cardRect, 44f, 44f, cardPaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = template.accentColor
            alpha = 72
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        canvas.drawRoundRect(cardRect, 44f, 44f, borderPaint)

        // 古典双线内框与四角书卷纹饰
        val innerRect = RectF(cardRect.left + 24f, cardRect.top + 24f, cardRect.right - 24f, cardRect.bottom - 24f)
        val innerBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = template.accentColor
            alpha = 38
            style = Paint.Style.STROKE
            strokeWidth = 1.6f
        }
        canvas.drawRoundRect(innerRect, 28f, 28f, innerBorderPaint)

        val cornerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = template.accentColor
            alpha = 120
            style = Paint.Style.STROKE
            strokeWidth = 3f
            strokeCap = Paint.Cap.ROUND
        }
        val arm = 26f
        val pad = 38f
        // 左上 / 右上 / 左下 / 右下折角纹
        canvas.drawLine(cardRect.left + pad, cardRect.top + pad + arm, cardRect.left + pad, cardRect.top + pad, cornerPaint)
        canvas.drawLine(cardRect.left + pad, cardRect.top + pad, cardRect.left + pad + arm, cardRect.top + pad, cornerPaint)
        canvas.drawLine(cardRect.right - pad - arm, cardRect.top + pad, cardRect.right - pad, cardRect.top + pad, cornerPaint)
        canvas.drawLine(cardRect.right - pad, cardRect.top + pad, cardRect.right - pad, cardRect.top + pad + arm, cornerPaint)
        canvas.drawLine(cardRect.left + pad, cardRect.bottom - pad - arm, cardRect.left + pad, cardRect.bottom - pad, cornerPaint)
        canvas.drawLine(cardRect.left + pad, cardRect.bottom - pad, cardRect.left + pad + arm, cardRect.bottom - pad, cornerPaint)
        canvas.drawLine(cardRect.right - pad - arm, cardRect.bottom - pad, cardRect.right - pad, cardRect.bottom - pad, cornerPaint)
        canvas.drawLine(cardRect.right - pad, cardRect.bottom - pad, cardRect.right - pad, cardRect.bottom - pad - arm, cornerPaint)

        // 3. 顶部古典装饰引号与烫金短线
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = template.accentColor
        }
        canvas.drawRoundRect(RectF(140f, 162f, 232f, 171f), 5f, 5f, accentPaint)
        canvas.drawCircle(250f, 166.5f, 5f, accentPaint)

        val quoteMarkPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = template.accentColor
            alpha = 96
            textSize = 132f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        canvas.drawText("“", 128f, 300f, quoteMarkPaint)

        // 4. 核心金句多行排版
        val cleanQuote = quoteText.trim().take(260).ifBlank {
            "只有用心才能看得清，本质的东西用眼睛是看不见的。"
        }
        val quoteTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = template.primaryText
            textSize = if (cleanQuote.length > 120) 40f else 48f
            typeface = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
        }
        val contentWidth = width - 280

        // BUG-36：金句最多 260 字，按 40 号字排下来会超过底部书名所在位置。
        // 这里按「可用高度」自动缩小字号，缩到最小还放不下就截断加省略号。
        val maxQuoteHeight = (height - 326f - 320f).coerceAtLeast(180f)

        fun layoutOf(text: String): StaticLayout = StaticLayout.Builder
            .obtain(text, 0, text.length, quoteTextPaint, contentWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(18f, 1.25f)
            .setIncludePad(false)
            .build()

        var displayQuote = cleanQuote
        var quoteLayout = layoutOf(displayQuote)
        var fontSize = quoteTextPaint.textSize
        while (quoteLayout.height > maxQuoteHeight && fontSize > 26f) {
            fontSize -= 2f
            quoteTextPaint.textSize = fontSize
            quoteLayout = layoutOf(displayQuote)
        }
        if (quoteLayout.height > maxQuoteHeight) {
            var cut = displayQuote.length
            while (cut > 12) {
                cut -= 6
                val candidate = displayQuote.take(cut).trimEnd() + "…"
                val candidateLayout = layoutOf(candidate)
                if (candidateLayout.height <= maxQuoteHeight) {
                    displayQuote = candidate
                    quoteLayout = candidateLayout
                    break
                }
            }
        }

        canvas.save()
        canvas.translate(140f, 326f)
        quoteLayout.draw(canvas)
        canvas.restore()

        var nextY = 326f + quoteLayout.height + 48f

        // 5. 可选读者批注感悟区（左侧强调竖线 + 柔和底衬）
        val cleanNote = noteText.trim().take(120)
        if (cleanNote.isNotEmpty() && nextY < height - 380f) {
            val notePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = template.secondaryText
                textSize = 30f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.ITALIC)
            }
            val noteStr = "读后批注：$cleanNote"
            val noteLayout = StaticLayout.Builder
                .obtain(noteStr, 0, noteStr.length, notePaint, contentWidth - 44)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(10f, 1.2f)
                .build()

            val noteBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = template.accentColor
                alpha = 20
            }
            val noteBox = RectF(140f, nextY, width - 140f, nextY + noteLayout.height + 40f)
            canvas.drawRoundRect(noteBox, 18f, 18f, noteBgPaint)

            val noteBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = template.accentColor
                alpha = 185
            }
            canvas.drawRoundRect(
                RectF(140f, nextY + 12f, 150f, nextY + noteLayout.height + 28f),
                5f, 5f, noteBarPaint
            )

            canvas.save()
            canvas.translate(172f, nextY + 20f)
            noteLayout.draw(canvas)
            canvas.restore()
        }

        // 6. 底部书名出处、细腻分隔线与朱砂/烫金藏书印章
        val footerTop = height - 265f
        val footerRulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = template.accentColor
            alpha = 52
            strokeWidth = 2f
        }
        canvas.drawLine(140f, footerTop - 66f, width - 140f, footerTop - 66f, footerRulePaint)

        val bookPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = template.primaryText
            textSize = 36f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        val safeBook = "——《${bookTitle.take(20)}》"
        canvas.drawText(safeBook, 140f, footerTop, bookPaint)

        val metaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = template.secondaryText
            textSize = 28f
        }
        val dateStr = SimpleDateFormat("yyyy.MM.dd", Locale.CHINA).format(Date())
        val authorLine = if (author.isNotBlank()) "$author  ·  $dateStr" else dateStr
        canvas.drawText(authorLine, 148f, footerTop + 52f, metaPaint)

        val brandPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = template.accentColor
            textSize = 25f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText("悦读云 JoyRead · 藏书书摘", 148f, footerTop + 104f, brandPaint)

        // 右下角传统方印「悦读」
        val sealColor = if (template == QuoteCardTemplate.PAPER || template == QuoteCardTemplate.SEPIA) {
            0xFFB91C1C.toInt()
        } else {
            template.accentColor
        }
        val sealSize = 92f
        val sealLeft = width - 140f - sealSize
        val sealTop = footerTop - 22f
        val sealRect = RectF(sealLeft, sealTop, sealLeft + sealSize, sealTop + sealSize)
        val sealBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = sealColor
            alpha = 210
            style = Paint.Style.STROKE
            strokeWidth = 4f
        }
        val sealFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = sealColor
            alpha = 22
        }
        canvas.drawRoundRect(sealRect, 14f, 14f, sealFill)
        canvas.drawRoundRect(sealRect, 14f, 14f, sealBorder)

        val sealTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = sealColor
            alpha = 220
            textSize = 34f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        canvas.drawText("悦", sealRect.centerX(), sealRect.top + 40f, sealTextPaint)
        canvas.drawText("读", sealRect.centerX(), sealRect.top + 78f, sealTextPaint)

        return bitmap
    }

    /**
     * 使用 Android Scoped Storage (MediaStore) 保存高清书摘图至系统相册（免存储权限，符合应用商店隐私规范）
     */
    @Suppress("DEPRECATION")
    fun saveToGallery(context: Context, bitmap: Bitmap, ShareImmediately: Boolean = false): Uri? {
        val filename = "JoyRead_Quote_${System.currentTimeMillis()}.png"
        val resolver = context.contentResolver
        var uri: Uri? = null
        // 整个流程（含 insert）都必须在 try 里：
        // Android 8/9（API 26–28）未授予存储权限时 MediaStore.insert 会直接抛 SecurityException，
        // 原来 insert 写在 try 外面，调用方又是 rememberCoroutineScope（没有异常处理器），点「保存」就闪退。
        return try {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, filename)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/JoyRead")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                } else {
                    // API 28 及以下没有 RELATIVE_PATH，需要显式给出落盘路径（依赖 WRITE_EXTERNAL_STORAGE）
                    val dir = File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                        "JoyRead"
                    )
                    if (!dir.exists()) dir.mkdirs()
                    put(MediaStore.Images.Media.DATA, File(dir, filename).absolutePath)
                }
            }
            val inserted = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
            uri = inserted
            val wrote = resolver.openOutputStream(inserted)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            } ?: false
            if (!wrote) {
                // compress 返回 false 表示写入失败（磁盘满、位图已被回收等），删掉半成品条目
                runCatching { resolver.delete(inserted, null, null) }
                return null
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val doneValues = ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                }
                resolver.update(inserted, doneValues, null, null)
            }
            if (ShareImmediately) {
                // 图片已经存好了，分享面板唤不起来（无可用应用等）不应把已保存的图删掉
                runCatching {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "image/png"
                        putExtra(Intent.EXTRA_STREAM, inserted)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(Intent.createChooser(shareIntent, "分享悦读云书摘金句卡").apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    })
                }.onFailure { e -> android.util.Log.w("QuoteCardGenerator", "唤起分享失败", e) }
            }
            inserted
        } catch (e: Exception) {
            android.util.Log.e("QuoteCardGenerator", "保存书摘卡失败", e)
            // 同样要清掉半成品，避免相册里出现损坏条目
            uri?.let { u -> runCatching { resolver.delete(u, null, null) } }
            null
        }
    }
}
