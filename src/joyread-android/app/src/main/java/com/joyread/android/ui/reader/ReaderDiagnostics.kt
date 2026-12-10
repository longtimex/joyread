package com.joyread.android.ui.reader

import android.content.Context
import android.os.Build
import android.webkit.WebView
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A3：阅读器本地诊断日志。
 *
 * 阅读器白屏/降级这件事一直没有根因，因为出问题时没有任何现场信息可看。
 * 这里把关键事件写到应用私有目录（不接第三方 SDK、不上传）：
 * - 渲染器看门狗超时（附带 WebView 版本、机型、系统版本、章节数、HTML 长度）；
 * - 主文档加载失败 / HTTP 错误；
 * - JS 控制台告警与错误；
 * - 渲染进程崩溃（onRenderProcessGone）。
 *
 * 用 object 而不是注入的类，是因为调用点在 Compose 的 WebView 回调里，
 * 走 DI 会把 ReaderScreen 的参数表再撑大一圈。初始化在 Application 里完成。
 */
object ReaderDiagnostics {

    private const val FILE_NAME = "reader.log"
    private const val MAX_BYTES = 256 * 1024L
    private const val MAX_ENTRIES_ON_READ = 400

    @Volatile
    private var appContext: Context? = null

    private val timeFormat = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)
    private val lock = Any()

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    /** WebView 内核版本，很多渲染问题只在特定内核版本上出现。 */
    fun webViewVersion(): String = try {
        WebView.getCurrentWebViewPackage()?.let { "${it.packageName} ${it.versionName}" } ?: "unknown"
    } catch (_: Exception) {
        "unknown"
    }

    fun record(event: String, details: Map<String, Any?> = emptyMap()) {
        val context = appContext ?: return
        val line = buildString {
            append(timeFormat.format(Date()))
            append(' ')
            append(event)
            for ((key, value) in details) {
                append(' ')
                append(key)
                append('=')
                append(value?.toString()?.replace('\n', ' ')?.take(160) ?: "-")
            }
            append('\n')
        }
        synchronized(lock) {
            try {
                val dir = File(context.filesDir, "diagnostics").apply { mkdirs() }
                val file = File(dir, FILE_NAME)
                if (file.exists() && file.length() > MAX_BYTES) {
                    // 简单滚动：只保留最近一半，避免日志无限增长
                    val tail = file.readText().takeLast((MAX_BYTES / 2).toInt())
                    file.writeText(tail)
                }
                file.appendText(line)
            } catch (_: Exception) {
                // 日志写失败不能影响阅读
            }
        }
    }

    /**
     * 记录致命崩溃：先写一条摘要，再追加完整堆栈（不受 record 的 160 字截断限制）。
     * 由 JoyReadApplication 的全局未捕获异常处理器调用，运行在即将崩溃的线程上，必须同步落盘。
     */
    fun recordCrash(threadName: String, throwable: Throwable) {
        record(
            "FATAL_CRASH",
            environment() + mapOf(
                "thread" to threadName,
                "type" to throwable.javaClass.name,
                "msg" to (throwable.message ?: "-")
            )
        )
        val context = appContext ?: return
        val stack = throwable.stackTraceToString()
            .lineSequence()
            .take(60)
            .joinToString("\n") { "    $it" }
        synchronized(lock) {
            try {
                val dir = File(context.filesDir, "diagnostics").apply { mkdirs() }
                File(dir, FILE_NAME).appendText(stack + "\n")
            } catch (_: Throwable) {
            }
        }
    }

    fun environment(): Map<String, Any?> = mapOf(
        "webview" to webViewVersion(),
        "model" to Build.MODEL,
        "brand" to Build.BRAND,
        "sdk" to Build.VERSION.SDK_INT,
        "release" to Build.VERSION.RELEASE
    )

    fun readAll(): String {
        val context = appContext ?: return ""
        return try {
            val file = File(File(context.filesDir, "diagnostics"), FILE_NAME)
            if (!file.exists()) "" else file.readLines().takeLast(MAX_ENTRIES_ON_READ).joinToString("\n")
        } catch (_: Exception) {
            ""
        }
    }

    fun buildExportText(): String = buildString {
        appendLine("悦读云 Android 阅读器诊断日志")
        appendLine("生成时间：${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}")
        for ((key, value) in environment()) {
            appendLine("$key: $value")
        }
        appendLine("------")
        appendLine(readAll().ifBlank { "（暂无记录）" })
        // D10：把本地事件一并带出，方便判断「问题出在哪个环节」
        appendLine("------")
        appendLine(com.joyread.android.domain.analytics.LocalAnalytics.exportText())
    }

    fun clear() {
        val context = appContext ?: return
        synchronized(lock) {
            try {
                File(File(context.filesDir, "diagnostics"), FILE_NAME).delete()
            } catch (_: Exception) {
            }
        }
    }
}
