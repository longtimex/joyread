package com.joyread.android.data.remote

import com.google.gson.annotations.SerializedName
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

data class ProgressUpdatePayload(
    val bookId: Long,
    val locator: String,
    val progressPercent: Double,
    val currentChapterIndex: Int = 1,
    val devicePlatform: String = "ANDROID",
    val clientUpdatedAt: Long
)

data class AnnotationChangePayload(
    val uuid: String,
    val bookId: Long,
    val type: String = "HIGHLIGHT",
    val chapterIndex: Int = 1,
    val locatorRange: String,
    val quoteText: String,
    val noteContent: String,
    val color: String = "YELLOW",
    val deleted: Boolean = false,
    val baseVersion: Long = 0L,
    val clientUpdatedAt: Long
)

data class SyncPushRequest(
    val clientRequestId: String,
    val deviceId: String,
    val progressUpdates: List<ProgressUpdatePayload> = emptyList(),
    val annotationChanges: List<AnnotationChangePayload> = emptyList()
)

data class SyncConflictDto(
    val uuid: String,
    val resolvedVersion: Long,
    val backupCount: Int
)

data class ProgressDivergenceDto(
    val bookId: Long,
    val remoteLocator: String?
)

data class SyncPushResponse(
    val newCursor: Long = 0L,
    val serverTime: Long = 0L,
    val conflicts: List<SyncConflictDto> = emptyList(),
    val progressDivergences: List<ProgressDivergenceDto> = emptyList()
)

data class SyncPullResponse(
    val latestCursor: Long = 0L,
    val progressUpdates: List<RemoteProgressDto> = emptyList(),
    val annotations: List<RemoteAnnotationDto> = emptyList()
)

data class RemoteProgressDto(
    val bookId: Long,
    val locator: String,
    val progressPercent: Double,
    val currentChapterIndex: Int = 1,
    val devicePlatform: String = "WEB",
    val syncVersion: Long = 0L,
    val clientUpdatedAt: Long = 0L
)

data class RemoteAnnotationDto(
    val uuid: String,
    val bookId: Long,
    val type: String = "HIGHLIGHT",
    val chapterIndex: Int = 1,
    val locatorRange: String = "",
    val quoteText: String = "",
    val noteContent: String = "",
    val color: String = "YELLOW",
    val syncVersion: Long = 0L,
    val deleted: Boolean = false,
    val clientUpdatedAt: Long = 0L
)

data class WebClipRequest(
    val url: String,
    val html: String
)

data class WebClipResponse(
    @SerializedName("id")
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
        @Query("cursor") cursor: Long
    ): ApiEnvelope<SyncPullResponse>

    @POST("clipper/import")
    suspend fun clipWebArticle(
        @Header("Authorization") bearerToken: String,
        @Body request: WebClipRequest
    ): ApiEnvelope<WebClipResponse>
}
