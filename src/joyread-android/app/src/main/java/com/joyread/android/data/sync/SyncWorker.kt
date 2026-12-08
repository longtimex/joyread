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
import com.joyread.android.data.repository.OfflineFirstRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

/**
 * Android 后台补偿同步 Worker（WorkManager + HiltWorker + 指数退避 + 幂等 clientRequestId）
 * 对应 FR-03-2 弱网/断网离线阅读后自动补传，确保进度与批注零丢失。
 */
@HiltWorker
class SyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val repository: OfflineFirstRepository
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val token = inputData.getString(KEY_BEARER_TOKEN)?.takeIf { it.isNotBlank() } ?: return Result.failure()
        val userId = inputData.getLong(KEY_USER_ID, 0L)
        if (userId <= 0L) return Result.failure()

        return try {
            repository.flushPendingQueue(token)
            repository.pullRemoteDelta(token, userId)
            Result.success()
        } catch (_: Exception) {
            if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.failure()
        }
    }

    companion object {
        const val KEY_BEARER_TOKEN = "bearer_token"
        const val KEY_USER_ID = "user_id"
        private const val MAX_RETRIES = 5
        private const val UNIQUE_WORK_NAME = "joyread_offline_sync"

        fun enqueueConnectedSync(context: Context, bearerToken: String, userId: Long) {
            if (bearerToken.isBlank() || userId <= 0L) return
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val input = workDataOf(
                KEY_BEARER_TOKEN to bearerToken,
                KEY_USER_ID to userId
            )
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
    }
}
