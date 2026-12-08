package com.joyread.android.ui.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.joyread.android.MainActivity

/**
 * 桌面 4x2 快捷续读小组件（对应 UX-04：展示最近在读书籍进度与一键续读入口）
 */
class JoyReadWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val bookTitle = prefs.getString(KEY_LAST_BOOK_TITLE, "软件工程实践导论") ?: "悦读云"
        val progressPct = prefs.getFloat(KEY_LAST_PROGRESS_PCT, 12.5f)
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

            val views = RemoteViews(context.packageName, android.R.layout.simple_list_item_2).apply {
                setTextViewText(android.R.id.text1, "续读：《$bookTitle》")
                setTextViewText(android.R.id.text2, "云端进度 ${"%.1f".format(progressPct)}% · 点击直达阅读页")
                setOnClickPendingIntent(android.R.id.text1, pendingIntent)
                setOnClickPendingIntent(android.R.id.text2, pendingIntent)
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
    }
}
