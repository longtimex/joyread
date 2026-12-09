package com.joyread.android.data.auth

import com.google.gson.Gson
import com.joyread.android.data.prefs.JoyReadPreferences
import com.joyread.android.data.remote.ApiEnvelope
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.Route
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** /auth/refresh 的返回体。服务端每次刷新都会轮换 refresh token。 */
private data class RefreshResponse(
    val accessToken: String = "",
    val refreshToken: String = "",
    val expiresIn: Long = 0L
)

/**
 * BUG-25：access token 只有 2 小时有效期，过期后所有请求返回 401，
 * 而 refresh token 存下来后从未被使用 —— 界面还显示「已登录」，同步、AI、共读却全部失效。
 *
 * 这里在 OkHttp 层挂一个 Authenticator：收到 401 时用 refresh token 换新令牌并重放原请求；
 * 刷新也失败才清除会话并通知界面。
 */
@Singleton
class TokenAuthenticator @Inject constructor(
    private val prefs: JoyReadPreferences,
    private val tokenStore: TokenStore,
    private val dynamicHostInterceptor: Interceptor
) : Authenticator {

    private val gson = Gson()

    /**
     * 单独建一个不带 Authenticator 的客户端，避免刷新请求自己 401 时无限递归。
     * 复用了动态 host 拦截器，保证自定义服务器地址同样生效。
     */
    private val refreshClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor(dynamicHostInterceptor)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    override fun authenticate(route: Route?, response: Response): Request? {
        // 刷新接口本身 401 就不再重试，否则会死循环
        if (response.request.url.encodedPath.endsWith("/auth/refresh")) return null
        // 同一条请求最多重试两次
        if (responseCount(response) >= 2) return null

        synchronized(this) {
            val staleToken = response.request.header("Authorization")
                ?.removePrefix("Bearer ")
                ?.trim()

            // 并发请求同时收到 401 时，第一个线程刷新完，其余线程直接复用新令牌
            val current = prefs.accessToken
            if (current.isNotBlank() && current != staleToken) {
                return response.request.newBuilder()
                    .header("Authorization", "Bearer $current")
                    .build()
            }

            val refreshToken = prefs.refreshToken
            if (refreshToken.isBlank()) {
                tokenStore.markExpired()
                return null
            }

            val refreshed = refreshBlocking(refreshToken)
            if (refreshed == null) {
                tokenStore.markExpired()
                return null
            }
            tokenStore.save(refreshed.accessToken, refreshed.refreshToken)
            return response.request.newBuilder()
                .header("Authorization", "Bearer ${refreshed.accessToken}")
                .build()
        }
    }

    private fun refreshBlocking(refreshToken: String): RefreshResponse? = try {
        val url = prefs.serverBaseUrl.trimEnd('/') + "/auth/refresh"
        val body = gson.toJson(mapOf("refreshToken" to refreshToken))
            .toRequestBody("application/json; charset=utf-8".toMediaType())
        val request = Request.Builder().url(url).post(body).build()

        refreshClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                null
            } else {
                val raw = resp.body?.string().orEmpty()
                val envelope = gson.fromJson(raw, ApiEnvelope::class.java)
                @Suppress("UNCHECKED_CAST")
                val data = envelope?.data as? Map<String, Any?>
                val access = data?.get("accessToken")?.toString().orEmpty()
                val refresh = data?.get("refreshToken")?.toString().orEmpty()
                if (access.isBlank()) null else RefreshResponse(access, refresh)
            }
        }
    } catch (_: Exception) {
        // 断网时不要清掉会话：下次联网仍可用 refresh token 换新令牌
        null
    }

    private fun responseCount(response: Response): Int {
        var count = 1
        var prior = response.priorResponse
        while (prior != null) {
            count += 1
            prior = prior.priorResponse
        }
        return count
    }
}
