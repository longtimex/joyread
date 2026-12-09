package com.joyread.android.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.joyread.android.domain.clip.ClipResult
import com.joyread.android.domain.clip.WebClipper
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

/**
 * BUG-10：系统分享的网页长文在后台直接剪藏。
 *
 * 原来的实现只把 URL 写进 SharedPreferences，等 ViewModel 初始化时才消费。
 * 用户从微信分享完会直接回到微信，本应用的 MainActivity 不会重新走 onResume，
 * 于是这篇长文要等到下一次冷启动才出现 —— 看起来就像「分享没反应」。
 *
 * 改成分享时立刻提交一个联网约束的一次性任务，回到应用时书架里已经有这篇长文了。
 */
@HiltWorker
class WebClipWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val webClipper: WebClipper
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val url = inputData.getString(KEY_URL)?.takeIf { it.isNotBlank() } ?: return Result.failure()
        return when (val result = webClipper.clip(url)) {
            is ClipResult.Added, is ClipResult.Duplicate -> Result.success()
            is ClipResult.InvalidUrl -> Result.failure()
            // 断网或站点抓取失败：退避重试几次，仍然不行就放弃（URL 仍保留在书架上不影响）
            is ClipResult.Failed -> if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.failure()
        }
    }

    companion object {
        const val KEY_URL = "clip_url"
        private const val MAX_RETRIES = 3
        private const val UNIQUE_WORK_NAME = "joyread_web_clip"

        fun enqueue(context: Context, url: String) {
            if (url.isBlank()) return
            val request = OneTimeWorkRequestBuilder<WebClipWorker>()
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                )
                .setInputData(workDataOf(KEY_URL to url))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 20, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request
            )
        }
    }
}
