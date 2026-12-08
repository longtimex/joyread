package com.joyread.android.ui.reader

import android.webkit.JavascriptInterface

/**
 * WebView 混合阅读器 JSBridge 双向通信接口
 * 负责将 epub-renderer/index.html 的翻页、划词与点击事件安全透传至 Jetpack Compose 状态机。
 */
class JoyReadBridge(
    private val onProgressChanged: (locator: String, progressPct: Double, chapterIndex: Int) -> Unit,
    private val onQuoteSelected: (quoteText: String, locator: String) -> Unit,
    private val onToggleChrome: () -> Unit
) {
    @JavascriptInterface
    fun onRelocated(locator: String, progressPct: Double, chapterIndex: Int) {
        onProgressChanged(locator, progressPct, chapterIndex)
    }

    @JavascriptInterface
    fun onTextSelected(quoteText: String, locator: String) {
        if (quoteText.isNotBlank()) {
            onQuoteSelected(quoteText.trim(), locator)
        }
    }

    @JavascriptInterface
    fun onCenterTap() {
        onToggleChrome()
    }
}
