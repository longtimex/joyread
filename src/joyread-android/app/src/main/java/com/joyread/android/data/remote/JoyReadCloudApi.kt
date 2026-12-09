package com.joyread.android.data.remote

import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

data class AuthLoginRequest(
    val email: String,
    val password: String,
    val deviceId: String,
    val platform: String = "ANDROID",
    val deviceName: String = "Android-Phone"
)

data class AuthRegisterRequest(
    val email: String,
    val password: String,
    val nickname: String,
    val deviceId: String,
    val platform: String = "ANDROID",
    val deviceName: String = "Android-Phone"
)

data class RemoteUserDto(
    val id: Long = 0L,
    val email: String = "",
    val nickname: String = "",
    val role: String = "USER",
    val dailyGoalMin: Int = 30,
    val avgReadingCpm: Int = 300,
    val streakFreezeCount: Int = 1
)

data class AuthSessionResponse(
    val accessToken: String = "",
    val refreshToken: String = "",
    val deviceId: String? = null,
    val user: RemoteUserDto? = null
)

data class UserDeviceDto(
    val id: Long = 0L,
    val deviceId: String = "",
    val platform: String = "ANDROID",
    val deviceName: String = "",
    val lastActiveAt: Long = 0L
)

data class RemoteBookshelfItemDto(
    val bookId: Long = 0L,
    val title: String = "",
    val author: String = "",
    val format: String = "EPUB",
    val fileHash: String = "",
    val totalWords: Int = 0,
    val totalChapters: Int = 1,
    val categoryName: String = "默认书架",
    val readStatus: String = "WANT",
    val pinned: Boolean = false,
    val rating: Int? = null,
    val shortReview: String? = null,
    val deleted: Boolean = false
)

data class RemoteChapterDto(
    val chapterIndex: Int = 1,
    val title: String = "",
    val startLocator: String = "",
    val plainTextExcerpt: String = "",
    val summaryCache: String? = null,
    val wordCount: Int = 0
)

data class PreUploadRequest(
    val filename: String,
    val format: String,
    val fileHash: String,
    val fileSize: Long
)

data class PreUploadResponse(
    val instantHit: Boolean = false,
    val bookId: Long = 0L,
    val parseStatus: String = ""
)

data class CompleteUploadRequest(
    val contentBase64: String
)

data class HeartbeatRequest(
    val deltaSeconds: Int,
    val wordsRead: Int
)

data class HeartbeatResponse(
    val todayDurationSeconds: Int = 0,
    val goalAchieved: Boolean = false,
    val avgReadingCpm: Int = 300
)

data class CreateCardRequest(
    val bookId: Long,
    val annotationUuid: String?,
    val cardType: String,
    val frontContent: String,
    val backContent: String
)

/** BUG-30：与服务端 `submitReview(uid, uuid, rating, durationMs, today)` 对齐。 */
data class SubmitReviewRequest(
    val rating: Int,
    val durationMs: Int = 4000
)

data class CreateClubRequest(
    val bookId: Long,
    val name: String,
    val description: String,
    val spoilerGuardEnabled: Boolean = true
)

data class JoinClubRequest(
    val inviteCode: String
)

data class RemoteClubDto(
    val id: Long = 0L,
    val name: String = "",
    val description: String = "",
    val bookId: Long = 0L,
    val inviteCode: String = "",
    val spoilerGuardEnabled: Boolean = true,
    val memberCount: Int = 1
)

data class PublishClubPostRequest(
    val quoteText: String,
    val content: String,
    val unlockChapterIndex: Int
)

/**
 * 悦读云全功能 REST 接口契约（与后端 JoyReadApiDispatcher 完整对齐；保留原 JoyReadApi 供同步测试独立使用）
 */
interface JoyReadCloudApi {

    @POST("auth/login")
    suspend fun login(@Body request: AuthLoginRequest): ApiEnvelope<AuthSessionResponse>

    @POST("auth/register")
    suspend fun register(@Body request: AuthRegisterRequest): ApiEnvelope<AuthSessionResponse>

    @GET("user/devices")
    suspend fun listDevices(@Header("Authorization") bearerToken: String): ApiEnvelope<List<UserDeviceDto>>

    @DELETE("user/devices/{id}")
    suspend fun revokeDevice(
        @Header("Authorization") bearerToken: String,
        @Path("id") deviceRecordId: Long
    ): ApiEnvelope<Map<String, Boolean>>

    @PUT("user/preferences")
    suspend fun updatePreferences(
        @Header("Authorization") bearerToken: String,
        @Body prefs: Map<String, @JvmSuppressWildcards Any>
    ): ApiEnvelope<Map<String, Any>>

    @GET("bookshelf")
    suspend fun listBookshelf(
        @Header("Authorization") bearerToken: String,
        @Query("deleted") deleted: Boolean = false
    ): ApiEnvelope<List<RemoteBookshelfItemDto>>

    @GET("books/{bookId}/chapters")
    suspend fun getBookChapters(
        @Header("Authorization") bearerToken: String,
        @Path("bookId") bookId: Long
    ): ApiEnvelope<List<RemoteChapterDto>>

    @POST("books/pre-upload")
    suspend fun preUploadBook(
        @Header("Authorization") bearerToken: String,
        @Body request: PreUploadRequest
    ): ApiEnvelope<PreUploadResponse>

    @POST("books/{bookId}/complete")
    suspend fun completeUploadBook(
        @Header("Authorization") bearerToken: String,
        @Path("bookId") bookId: Long,
        @Body request: CompleteUploadRequest
    ): ApiEnvelope<Map<String, Any>>

    @DELETE("books/{bookId}")
    suspend fun moveBookToRecycleBin(
        @Header("Authorization") bearerToken: String,
        @Path("bookId") bookId: Long
    ): ApiEnvelope<Map<String, Any>>

    @POST("books/{bookId}/restore")
    suspend fun restoreBook(
        @Header("Authorization") bearerToken: String,
        @Path("bookId") bookId: Long
    ): ApiEnvelope<Map<String, Any>>

    @POST("review/cards")
    suspend fun createReviewCard(
        @Header("Authorization") bearerToken: String,
        @Body request: CreateCardRequest
    ): ApiEnvelope<Map<String, Any>>

    /** BUG-30：复习评分必须回传服务端，否则 Web 端永远显示「待复习」。 */
    @POST("review/cards/{uuid}/submit")
    suspend fun submitReviewCard(
        @Header("Authorization") bearerToken: String,
        @Path("uuid") cardUuid: String,
        @Body request: SubmitReviewRequest
    ): ApiEnvelope<Map<String, Any>>

    @POST("clubs")
    suspend fun createClub(
        @Header("Authorization") bearerToken: String,
        @Body request: CreateClubRequest
    ): ApiEnvelope<RemoteClubDto>

    @POST("clubs/join")
    suspend fun joinClub(
        @Header("Authorization") bearerToken: String,
        @Body request: JoinClubRequest
    ): ApiEnvelope<RemoteClubDto>

    @POST("clubs/{clubId}/posts")
    suspend fun publishClubPost(
        @Header("Authorization") bearerToken: String,
        @Path("clubId") clubId: Long,
        @Body request: PublishClubPostRequest
    ): ApiEnvelope<Map<String, Any>>

    @POST("stats/heartbeat")
    suspend fun recordHeartbeat(
        @Header("Authorization") bearerToken: String,
        @Body request: HeartbeatRequest
    ): ApiEnvelope<HeartbeatResponse>

    @POST("stats/pomodoro/complete")
    suspend fun completePomodoro(
        @Header("Authorization") bearerToken: String,
        @Body request: Map<String, Int>
    ): ApiEnvelope<Map<String, Any>>

    @POST("stats/freeze/use")
    suspend fun useStreakFreeze(
        @Header("Authorization") bearerToken: String,
        @Body request: Map<String, String>
    ): ApiEnvelope<Map<String, Any>>
}
