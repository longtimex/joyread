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
 * 桌面 4x2 快捷续读小组件（对应 UX-04：纸感圆角卡片、可视化进度条与一键续读入口）
 */
class JoyReadWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val bookTitle = prefs.getString(KEY_LAST_BOOK_TITLE, "软件工程实践导论") ?: "悦读云"
        val progressPct = prefs.getFloat(KEY_LAST_PROGRESS_PCT, 45.0f).coerceIn(0f, 100f)
        val bookId = prefs.getLong(KEY_LAST_BOOK_ID, 1002L)

        for (appWidgetId in appWidgetIds) {
            val launchIntent = Intent(context, MainActivity::class.java).apply {
                putExtra(EXTRA_RESUME_BOOK_ID, bookId)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                appWidgetId,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val views = RemoteViews(context.packageName, R.layout.widget_joyread).apply {
                setTextViewText(R.id.widget_book_title, "《$bookTitle》")
                setProgressBar(R.id.widget_progress_bar, 100, progressPct.toInt(), false)
                setTextViewText(
                    R.id.widget_book_progress,
                    "已读 ${"%.1f".format(progressPct)}% · 点击直达上次阅读锚点"
                )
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
    }
}
