package com.joyread.android.domain.share

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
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

        // 1. 外层渐变画布背景
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, width.toFloat(), height.toFloat(),
                template.bgStart, template.bgEnd, Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        // 2. 内层书签纸卡片与描边
        val cardRect = RectF(72f, 84f, width - 72f, height - 84f)
        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = template.cardBg
        }
        canvas.drawRoundRect(cardRect, 44f, 44f, cardPaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = template.accentColor
            alpha = 70
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        canvas.drawRoundRect(cardRect, 44f, 44f, borderPaint)

        // 3. 顶部古典装饰引号与烫金短线
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = template.accentColor
        }
        canvas.drawRoundRect(RectF(140f, 162f, 236f, 172f), 5f, 5f, accentPaint)

        val quoteMarkPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = template.accentColor
            alpha = 90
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

        // 5. 可选读者批注感悟区
        val cleanNote = noteText.trim().take(120)
        if (cleanNote.isNotEmpty() && nextY < height - 380f) {
            val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = template.secondaryText
                alpha = 60
                strokeWidth = 2f
            }
            canvas.drawLine(140f, nextY, width - 140f, nextY, dividerPaint)
            nextY += 36f

            val notePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = template.secondaryText
                textSize = 32f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.ITALIC)
            }
            val noteStr = "读后批注：$cleanNote"
            val noteLayout = StaticLayout.Builder
                .obtain(noteStr, 0, noteStr.length, notePaint, contentWidth)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(10f, 1.2f)
                .build()
            canvas.save()
            canvas.translate(140f, nextY)
            noteLayout.draw(canvas)
            canvas.restore()
        }

        // 6. 底部书名出处与悦读云品牌印章
        val footerTop = height - 265f
        val bookPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = template.primaryText
            textSize = 36f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        val safeBook = "——《${bookTitle.take(22)}》"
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
            textSize = 26f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText("悦读云 JoyRead Cloud · 书摘典藏", 148f, footerTop + 104f, brandPaint)

        return bitmap
    }

    /**
     * 使用 Android Scoped Storage (MediaStore) 保存高清书摘图至系统相册（免存储权限，符合应用商店隐私规范）
     */
    fun saveToGallery(context: Context, bitmap: Bitmap, ShareImmediately: Boolean = false): Uri? {
        val filename = "JoyRead_Quote_${System.currentTimeMillis()}.png"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, filename)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/JoyRead")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        return try {
            resolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val doneValues = ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                }
                resolver.update(uri, doneValues, null, null)
            }
            if (ShareImmediately) {
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "image/png"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(Intent.createChooser(shareIntent, "分享悦读云书摘金句卡").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
            }
            uri
        } catch (_: Exception) {
            null
        }
    }
}
