package com.joyread.android.data.remote

import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Query

data class ApiEnvelope<T>(
    val code: Int,
    val message: String,
    val data: T?
)

data class SyncPushRequest(
    val clientRequestId: String,
    val deviceId: String,
    val bookId: Long,
    val locator: String,
    val progressPct: Double,
    val clientUpdatedAt: Long
)

data class SyncPushResponse(
    val serverVersion: Long,
    val conflictArchived: Boolean,
    val appliedLocator: String
)

data class SyncPullResponse(
    val latestServerVersion: Long,
    val progresses: List<RemoteProgressDto>,
    val annotations: List<RemoteAnnotationDto>
)

data class RemoteProgressDto(
    val bookId: Long,
    val locator: String,
    val progressPct: Double,
    val version: Long,
    val updatedAt: Long
)

data class RemoteAnnotationDto(
    val annotationUuid: String,
    val bookId: Long,
    val startLocator: String,
    val endLocator: String,
    val quoteText: String,
    val noteContent: String,
    val color: String,
    val version: Long,
    val deleted: Boolean
)

data class WebClipRequest(
    val sourceUrl: String,
    val title: String? = null
)

data class WebClipResponse(
    val bookId: Long,
    val title: String,
    val format: String
)

interface JoyReadApi {
    @POST("sync/push")
    suspend fun pushSync(
        @Header("Authorization") bearerToken: String,
        @Body request: SyncPushRequest
    ): ApiEnvelope<SyncPushResponse>

    @GET("sync/pull")
    suspend fun pullSync(
        @Header("Authorization") bearerToken: String,
        @Query("sinceVersion") sinceVersion: Long
    ): ApiEnvelope<SyncPullResponse>

    @POST("books/clip")
    suspend fun clipWebArticle(
        @Header("Authorization") bearerToken: String,
        @Body request: WebClipRequest
    ): ApiEnvelope<WebClipResponse>
}
