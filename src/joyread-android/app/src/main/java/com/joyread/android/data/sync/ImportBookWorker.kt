package com.joyread.android.data.sync

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.joyread.android.R
import com.joyread.android.domain.imports.BookImporter
import com.joyread.android.domain.imports.ImportOutcome
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import androidx.core.net.toUri

/**
 * A4：本地电子书导入改为 WorkManager 前台任务。
 *
 * 原来导入跑在 `viewModelScope` 里，用户切到别的应用、进程被系统回收时导入会静默中断
 * （大文件尤其明显）。现在带进度通知，切走也继续跑完，结束后用通知告知结果。
 */
@HiltWorker
class ImportBookWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val bookImporter: BookImporter
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val uriString = inputData.getString(KEY_URI)?.takeIf { it.isNotBlank() } ?: return Result.failure()
        val uri = uriString.toUri()

        runCatching {
            setForeground(ForegroundInfo(NOTIFICATION_ID, buildNotification(0.02f, "准备导入…")))
        }

        return try {
            val outcome = bookImporter.import(uri) { fraction, label ->
                setProgress(workDataOf(KEY_PROGRESS to fraction, KEY_LABEL to label))
                runCatching {
                    setForeground(ForegroundInfo(NOTIFICATION_ID, buildNotification(fraction, label)))
                }
            }
            when (outcome) {
                is ImportOutcome.Imported -> {
                    notifyResult("《${outcome.title}》已导入", "共 ${outcome.chapterCount} 章，已加入书架")
                    recordOutcome(null)
                    Result.success(workDataOf(KEY_TITLE to outcome.title))
                }
                is ImportOutcome.Duplicate -> {
                    notifyResult("已在书架中", "《${outcome.title}》无需重复导入")
                    recordOutcome(null)
                    Result.success()
                }
                is ImportOutcome.Failed -> {
                    notifyResult("导入失败", outcome.reason)
                    recordOutcome(outcome.reason)
                    Result.failure(workDataOf(KEY_ERROR to outcome.reason))
                }
            }
        } catch (e: Exception) {
            val reason = e.message ?: "文件可能已损坏或格式不受支持"
            notifyResult("导入失败", reason)
            recordOutcome("${e.javaClass.simpleName}: $reason")
            Result.failure()
        }
    }

    /**
     * 把导入结果写进应用内可读的位置。
     * 通知权限被拒时（Android 13+ 常见），用户完全看不到失败原因，
     * 只能感知到「导入没反应」，这里留一份供 UI 下次回到前台时提示。
     */
    private fun recordOutcome(error: String?) {
        runCatching {
            applicationContext
                .getSharedPreferences(PREFS_IMPORT, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LAST_ERROR, error)
                .putLong(KEY_LAST_ERROR_AT, System.currentTimeMillis())
                .apply()
        }
    }

    private fun buildNotification(progress: Float, label: String): Notification {
        ensureChannel()
        return NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setContentTitle("正在导入电子书")
            .setContentText(label)
            .setSmallIcon(R.drawable.ic_cloud_sync)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, (progress * 100).toInt().coerceIn(0, 100), false)
            .build()
    }

    private fun notifyResult(title: String, text: String) {
        ensureChannel()
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_cloud_sync)
            .setAutoCancel(true)
            .build()
        runCatching {
            (applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .notify(NOTIFICATION_ID + 1, notification)
        }
    }

    private fun ensureChannel() {
        runCatching {
            val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "书籍导入", NotificationManager.IMPORTANCE_LOW)
                )
            }
        }
    }

    companion object {
        const val KEY_URI = "import_uri"
        const val KEY_PROGRESS = "import_progress"
        const val KEY_LABEL = "import_label"
        const val KEY_TITLE = "import_title"
        const val KEY_ERROR = "import_error"

        /** 导入结果落盘位置，供 UI 在没有通知权限时仍能告知用户成败。 */
        const val PREFS_IMPORT = "joyread_import"
        const val KEY_LAST_ERROR = "last_error"
        const val KEY_LAST_ERROR_AT = "last_error_at"

        private const val CHANNEL_ID = "joyread_import"
        private const val NOTIFICATION_ID = 4201
        private const val UNIQUE_WORK_NAME = "joyread_book_import"

        fun enqueue(context: Context, uri: Uri): java.util.UUID {
            val request = OneTimeWorkRequestBuilder<ImportBookWorker>()
                .setInputData(workDataOf(KEY_URI to uri.toString()))
                .build()
            // 原为 ExistingWorkPolicy.KEEP：只要上一次导入还在排队/运行，新请求会被
            // 直接丢弃，而 UI 侧照样提示「已开始导入」，表现为「点了没反应、导入不了」。
            // APPEND_OR_REPLACE 会把新任务追加到队尾（前置失败则替换），保证每次点击都执行。
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request
            )
            // 返回 id 供上层查询任务是否真的被执行（Worker 创建失败时 doWork 不会跑，
            // 任务直接进入 FAILED，没有任何通知，只能靠状态查询发现）
            return request.id
        }
    }
}
