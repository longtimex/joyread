package com.joyread.android.ui.reader

import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface

/**
 * WebView 混合阅读器 JSBridge 双向通信接口
 * 负责将 epub-renderer/index.html 的翻页、划词、中心轻触与学术脚注悬浮点击事件安全切回主线程。
 */
class JoyReadBridge(
    private val onProgressChanged: (locator: String, progressPct: Double, chapterIndex: Int) -> Unit,
    private val onQuoteSelected: (quoteText: String, locator: String) -> Unit,
    private val onToggleChrome: () -> Unit,
    private val onFootnoteTap: (noteText: String) -> Unit = {}
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun onRelocated(locator: String, progressPct: Double, chapterIndex: Int) {
        mainHandler.post {
            onProgressChanged(locator, progressPct, chapterIndex)
        }
    }

    @JavascriptInterface
    fun onTextSelected(quoteText: String, locator: String) {
        val trimmed = quoteText.trim()
        if (trimmed.isNotEmpty()) {
            mainHandler.post {
                onQuoteSelected(trimmed, locator)
            }
        }
    }

    @JavascriptInterface
    fun onCenterTap() {
        mainHandler.post {
            onToggleChrome()
        }
    }

    @JavascriptInterface
    fun onFootnoteClicked(noteText: String) {
        val trimmed = noteText.trim()
        if (trimmed.isNotEmpty()) {
            mainHandler.post {
                onFootnoteTap(trimmed)
            }
        }
    }
}
