package com.joyread.android.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.joyread.android.data.prefs.JoyReadPreferences
import com.joyread.android.data.repository.OfflineFirstRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

/**
 * Android 后台补偿同步 Worker（WorkManager + HiltWorker + 指数退避 + 幂等 clientRequestId）
 * 对应 FR-03-2 弱网/断网离线阅读后自动补传，确保进度与批注零丢失。
 *
 * 安全与可靠性（H2）：
 * - 令牌**不再**写进 inputData：那会把明文令牌落到 WorkManager 自己的 SQLite 里，
 *   而且 access token 只有 2 小时有效期，退避重试时拿的还是旧令牌；
 * - 每次执行都从本地偏好里读取最新令牌，Worker 只携带 userId。
 */
@HiltWorker
class SyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val repository: OfflineFirstRepository,
    private val prefs: JoyReadPreferences
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val token = prefs.accessToken.takeIf { it.isNotBlank() } ?: return Result.success()
        val userId = prefs.userId
        if (userId <= 0L) return Result.success()
        val bearer = "Bearer $token"

        val flush = try {
            repository.flushPendingQueue(bearer)
        } catch (_: Exception) {
            return retryOrGiveUp()
        }

        // 401：Authenticator 已经尝试过刷新，仍然失败说明登录态彻底过期，
        // 继续重试只会空转，交给界面提示用户重新登录
        if (flush.authExpired) return Result.success()
        // 断网 / 服务端 5xx：不计入失败次数，退避重试即可
        if (flush.networkError) return retryOrGiveUp()

        return try {
            repository.pullRemoteDelta(bearer, userId)
            Result.success()
        } catch (_: Exception) {
            retryOrGiveUp()
        }
    }

    private fun retryOrGiveUp(): Result =
        if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.failure()

    companion object {
        const val KEY_USER_ID = "user_id"
        private const val MAX_RETRIES = 8
        private const val UNIQUE_WORK_NAME = "joyread_offline_sync"
        private const val PERIODIC_WORK_NAME = "joyread_periodic_sync"

        fun enqueueConnectedSync(context: Context, userId: Long) {
            if (userId <= 0L) return
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val input = workDataOf(KEY_USER_ID to userId)
            val request = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(constraints)
                .setInputData(input)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request
            )
        }

        /**
         * A2：每 6 小时一次的兜底同步。
         *
         * 一次性任务只在"有改动"时提交，如果那次提交因为系统限制被丢弃、或者用户换机后
         * 只在别的设备上改过数据，本地就会长期停在旧状态。周期任务保证最迟 6 小时内对齐一次。
         * 未登录时 Worker 会直接返回 success，不会产生额外请求。
         */
        fun schedulePeriodicSync(context: Context) {
            val request = PeriodicWorkRequestBuilder<SyncWorker>(6, TimeUnit.HOURS)
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }

        /** 退出登录时取消已排队的同步任务，避免带着旧账号的令牌继续执行（BUG-28）。 */
        fun cancelConnectedSync(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK_NAME)
        }
    }
}
