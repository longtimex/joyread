package com.joyread.android

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import com.joyread.android.data.sync.WebClipWorker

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
                // BUG-10：直接提交后台剪藏任务。
                // 只写 SharedPreferences 的话，用户分享完回到微信，本应用不会重新初始化，
                // 这篇长文要等下次冷启动才被处理。
                WebClipWorker.enqueue(this, url)
                enqueueClipUrl(url)
                Toast.makeText(this, "已提交悦读云网页剪藏：$url", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "未检测到有效网页链接", Toast.LENGTH_SHORT).show()
            }
        }
        finish()
    }

    /**
     * 仍然保留一份轻量队列：WorkManager 在极端情况下（进程被杀、系统限制后台）可能延迟执行，
     * 下次打开应用时由 ViewModel 兜底消费，保证分享的链接不会丢。
     */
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
