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

    /**
     * 把 JS 线程回调切到主线程执行，并隔离异常。
     *
     * Handler.post 的 Runnable 一旦抛异常，会直接终止主线程（表现为闪退）。
     * 这些回调会触发进度落盘、划词弹窗、脚注浮层等业务逻辑，
     * 其中任何一步失败都不该让整个阅读器崩掉。
     */
    private fun postSafely(tag: String, action: () -> Unit) {
        mainHandler.post {
            runCatching(action).onFailure { e ->
                android.util.Log.e("JoyReadBridge", "$tag 执行失败", e)
            }
        }
    }

    @JavascriptInterface
    fun onRelocated(locator: String, progressPct: Double, chapterIndex: Int) {
        postSafely("onRelocated") {
            onProgressChanged(locator, progressPct, chapterIndex)
        }
    }

    @JavascriptInterface
    fun onTextSelected(quoteText: String, locator: String) {
        val trimmed = quoteText.trim()
        if (trimmed.isNotEmpty()) {
            postSafely("onTextSelected") {
                onQuoteSelected(trimmed, locator)
            }
        }
    }

    @JavascriptInterface
    fun onCenterTap() {
        postSafely("onCenterTap") {
            onToggleChrome()
        }
    }

    @JavascriptInterface
    fun onFootnoteClicked(noteText: String) {
        val trimmed = noteText.trim()
        if (trimmed.isNotEmpty()) {
            postSafely("onFootnoteClicked") {
                onFootnoteTap(trimmed)
            }
        }
    }
}
