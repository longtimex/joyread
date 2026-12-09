package com.joyread.android.data.auth

import com.joyread.android.data.prefs.JoyReadPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 令牌读写与会话状态的唯一入口。
 *
 * 把 access / refresh token 的读写收敛到一个类里，方便后续替换成
 * Keystore 加密存储（4.1），也让「登录已过期」这件事有一个统一的出口：
 * OkHttp 的 Authenticator 在后台线程刷新失败时调用 [markExpired]，
 * 界面通过 [sessionExpired] 收到通知并提示用户重新登录（BUG-25）。
 */
@Singleton
class TokenStore @Inject constructor(
    private val prefs: JoyReadPreferences
) {
    private val _sessionExpired = MutableStateFlow(false)
    val sessionExpired: StateFlow<Boolean> = _sessionExpired.asStateFlow()

    fun accessToken(): String = prefs.accessToken

    fun refreshToken(): String = prefs.refreshToken

    fun bearerOrNull(): String? =
        prefs.accessToken.takeIf { it.isNotBlank() }?.let { "Bearer $it" }

    fun save(accessToken: String, refreshToken: String) {
        prefs.accessToken = accessToken
        if (refreshToken.isNotBlank()) prefs.refreshToken = refreshToken
        _sessionExpired.value = false
    }

    /** 刷新令牌也失效：清掉本地会话，并通知界面提示重新登录。 */
    fun markExpired() {
        prefs.clearAuthSessionOnly()
        _sessionExpired.value = true
    }

    fun acknowledgeExpired() {
        _sessionExpired.value = false
    }
}
