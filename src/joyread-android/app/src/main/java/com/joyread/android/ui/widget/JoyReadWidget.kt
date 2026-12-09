package com.joyread.android.ui.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.joyread.android.MainActivity
import com.joyread.android.R

/**
 * 桌面 4x2 快捷续读小组件（对应 UX-04：首次下载默认 0% 未读真实态，开始阅读后同步展示当前书名与真实进度）
 */
class JoyReadWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val bookId = prefs.getLong(KEY_LAST_BOOK_ID, -1L)
        val bookTitle = prefs.getString(KEY_LAST_BOOK_TITLE, null)
        val progressPct = prefs.getFloat(KEY_LAST_PROGRESS_PCT, 0f).coerceIn(0f, 100f)
        val hasStartedReading = bookId > 0L && !bookTitle.isNullOrBlank() && bookTitle != "暂未开始阅读"

        for (appWidgetId in appWidgetIds) {
            val launchIntent = Intent(context, MainActivity::class.java).apply {
                if (hasStartedReading) {
                    putExtra(EXTRA_RESUME_BOOK_ID, bookId)
                }
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                appWidgetId,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val views = RemoteViews(context.packageName, R.layout.widget_joyread).apply {
                if (hasStartedReading) {
                    setTextViewText(R.id.widget_book_title, "《$bookTitle》")
                    setProgressBar(R.id.widget_progress_bar, 100, progressPct.toInt(), false)
                    setTextViewText(
                        R.id.widget_book_progress,
                        "已读 ${"%.1f".format(progressPct)}% · 点击直达上次阅读锚点"
                    )
                    setTextViewText(R.id.widget_cta_badge, "继续读")
                } else {
                    // BUG-38：空状态文案要和实际情况一致 —— 首次安装时书架是空的，
                    // 原来写「内置公版典籍离线即读」会让人以为已经有书了。
                    setTextViewText(R.id.widget_book_title, "导入第一本书开始阅读")
                    setProgressBar(R.id.widget_progress_bar, 100, 0, false)
                    setTextViewText(
                        R.id.widget_book_progress,
                        "当前书架为空 · 点击去书架导入 EPUB / TXT / PDF"
                    )
                    setTextViewText(R.id.widget_cta_badge, "去书架")
                }
                setOnClickPendingIntent(R.id.widget_root, pendingIntent)
            }
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }

    companion object {
        const val PREFS_NAME = "joyread_widget_state"
        const val KEY_LAST_BOOK_ID = "last_book_id"
        const val KEY_LAST_BOOK_TITLE = "last_book_title"
        const val KEY_LAST_PROGRESS_PCT = "last_progress_pct"
        const val EXTRA_RESUME_BOOK_ID = "extra_resume_book_id"

        fun updateWidgetState(context: Context, bookId: Long, bookTitle: String, progressPct: Float) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putLong(KEY_LAST_BOOK_ID, bookId)
                .putString(KEY_LAST_BOOK_TITLE, bookTitle)
                .putFloat(KEY_LAST_PROGRESS_PCT, progressPct.coerceIn(0f, 100f))
                .apply()

            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, JoyReadWidgetProvider::class.java))
            if (ids.isNotEmpty()) {
                val intent = Intent(context, JoyReadWidgetProvider::class.java).apply {
                    action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
                }
                context.sendBroadcast(intent)
            }
        }

        /**
         * BUG-38：被删除的书如果正是小组件上显示的那本，就清空小组件。
         * 只清自己，不动用户正在读的另一本书。
         */
        fun clearIfShowing(context: Context, bookId: Long) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            if (prefs.getLong(KEY_LAST_BOOK_ID, -1L) != bookId) return
            updateWidgetState(context, -1L, "暂未开始阅读", 0f)
        }
    }
}
