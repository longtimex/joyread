package com.joyread.android

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast

/**
 * Android 系统分享面板接收器（对应 FR-02-7 网页剪藏直达书架）
 * 捕获微信/浏览器等外部 App 分享的 URL，提取有效链接并投递至后台剪藏任务队列。
 */
class ShareReceiverActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent?.action == Intent.ACTION_SEND && intent.type?.startsWith("text/plain") == true) {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            val url = extractFirstHttpUrl(sharedText)
            if (url != null) {
                enqueueClipUrl(url)
                Toast.makeText(this, "已提交悦读云网页剪藏：$url", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "未检测到有效网页链接", Toast.LENGTH_SHORT).show()
            }
        }
        finish()
    }

    private fun enqueueClipUrl(url: String) {
        val prefs = getSharedPreferences("joyread_clip_queue", MODE_PRIVATE)
        val existing = prefs.getStringSet("pending_urls", emptySet()).orEmpty().toMutableSet()
        existing.add(url)
        prefs.edit().putStringSet("pending_urls", existing).apply()
    }

    companion object {
        private val URL_REGEX = Regex("https?://[\\w\\-._~:/?#\\[\\]@!$&'()*+,;=%]+")
        private const val TRAILING_PUNCTUATION = ".,;:!?)]}>\"'"

        fun extractFirstHttpUrl(raw: String): String? {
            val matched = URL_REGEX.find(raw)?.value ?: return null
            return matched.trimEnd { it in TRAILING_PUNCTUATION }.takeIf { it.length > 8 }
        }
    }
}
