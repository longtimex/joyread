package com.joyread.android.data.repository

import com.joyread.android.data.remote.JoyReadCloudApi
import com.joyread.android.data.remote.SubmitReviewRequest
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 书籍回收站相关的云端操作。
 *
 * 单独抽成接口是为了两件事：
 * 1. 让 [OfflineFirstRepository] 不必依赖整个 [JoyReadCloudApi]（十几个方法），单元测试只需要实现两个方法；
 * 2. BUG-08：删除/恢复改成同步队列里的一条记录后，由仓库统一冲刷，不再依赖 ViewModel 里的倒计时协程。
 */
interface RemoteBookOps {
    suspend fun moveToRecycleBin(bearerToken: String, bookId: Long): Boolean

    suspend fun restore(bearerToken: String, bookId: Long): Boolean
}

@Singleton
class CloudRemoteBookOps @Inject constructor(
    private val cloudApi: JoyReadCloudApi
) : RemoteBookOps {

    override suspend fun moveToRecycleBin(bearerToken: String, bookId: Long): Boolean =
        cloudApi.moveBookToRecycleBin(bearerToken, bookId).code == 200

    override suspend fun restore(bearerToken: String, bookId: Long): Boolean =
        cloudApi.restoreBook(bearerToken, bookId).code == 200
}

/**
 * BUG-30：复习评分的云端回传。
 * 单独抽接口的理由同 [RemoteBookOps]：仓库只需要一个方法，单元测试也好造替身。
 */
interface RemoteReviewOps {
    suspend fun submitReview(bearerToken: String, cardUuid: String, rating: Int, durationMs: Int): Boolean
}

@Singleton
class CloudRemoteReviewOps @Inject constructor(
    private val cloudApi: JoyReadCloudApi
) : RemoteReviewOps {

    override suspend fun submitReview(
        bearerToken: String,
        cardUuid: String,
        rating: Int,
        durationMs: Int
    ): Boolean = cloudApi.submitReviewCard(
        bearerToken,
        cardUuid,
        SubmitReviewRequest(rating = rating, durationMs = durationMs)
    ).code == 200
}
