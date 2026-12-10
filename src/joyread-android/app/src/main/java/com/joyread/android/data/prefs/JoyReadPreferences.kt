package com.joyread.android.data.prefs

import android.content.Context
import com.joyread.android.BuildConfig
import com.joyread.android.data.auth.SecureTokenCipher
import com.joyread.android.data.local.ColdStartSeedData
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.YearMonth
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 悦读云应用商店合规偏好与会话状态存储
 * - 严格遵守安卓应用商店隐私合规要求：不采集 ANDROID_ID/IMEI/MAC，仅生成应用沙盒内随机匿名同步标识；
 * - 未同意《用户协议》与《隐私政策》前禁止任何网络同步或外部分享队列消费；
 * - 所有阅读指标均以真实初始规律值起步（30分钟目标、300字/分初始读速、每月1张连胜保护卡、0次番茄钟）。
 */
@Singleton
class JoyReadPreferences @Inject constructor(
    @ApplicationContext private val context: Context,
    private val tokenCipher: SecureTokenCipher
) {
    private val prefs = context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)

    /**
     * A2 / M4：令牌落盘前用 Keystore 里的 AES-GCM 加密。
     * 加解密失败时回退到明文，宁可少一层加密也不能让用户登录不上。
     */
    private fun readSecret(key: String): String {
        val raw = prefs.getString(key, "").orEmpty()
        if (raw.isBlank()) return ""
        return tokenCipher.decrypt(raw).orEmpty()
    }

    private fun writeSecret(key: String, value: String) {
        if (value.isBlank()) {
            prefs.edit().remove(key).apply()
            return
        }
        val stored = tokenCipher.encrypt(value) ?: value
        prefs.edit().putString(key, stored).apply()
    }

    var privacyAccepted: Boolean
        get() = prefs.getBoolean(KEY_PRIVACY_ACCEPTED, false)
        set(value) = prefs.edit().putBoolean(KEY_PRIVACY_ACCEPTED, value).apply()

    var authOnboardingHandled: Boolean
        get() = prefs.getBoolean(KEY_AUTH_ONBOARDING_HANDLED, false)
        set(value) = prefs.edit().putBoolean(KEY_AUTH_ONBOARDING_HANDLED, value).apply()

    var accessToken: String
        get() = readSecret(KEY_ACCESS_TOKEN)
        set(value) = writeSecret(KEY_ACCESS_TOKEN, value)

    var refreshToken: String
        get() = readSecret(KEY_REFRESH_TOKEN)
        set(value) = writeSecret(KEY_REFRESH_TOKEN, value)

    var userId: Long
        get() = prefs.getLong(KEY_USER_ID, 0L)
        set(value) = prefs.edit().putLong(KEY_USER_ID, value).apply()

    /**
     * 上一次登录（也就是本机数据当前归属）的账号 ID。
     * 退出登录时保留，换账号登录时用它判断是否需要隔离本地数据（BUG-28）。
     */
    var lastOwnerUserId: Long
        get() = prefs.getLong(KEY_LAST_OWNER_USER_ID, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_OWNER_USER_ID, value).apply()

    var userEmail: String
        get() = prefs.getString(KEY_USER_EMAIL, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_USER_EMAIL, value).apply()

    var userNickname: String
        get() = prefs.getString(KEY_USER_NICKNAME, "本地书友").orEmpty().ifBlank { "本地书友" }
        set(value) = prefs.edit().putString(KEY_USER_NICKNAME, value).apply()

    var serverBaseUrl: String
        get() = normalizeBaseUrl(prefs.getString(KEY_SERVER_URL, BuildConfig.API_BASE_URL).orEmpty())
        set(value) = prefs.edit().putString(KEY_SERVER_URL, normalizeBaseUrl(value)).apply()

    var dailyGoalMin: Int
        get() = prefs.getInt(KEY_DAILY_GOAL_MIN, ColdStartSeedData.INITIAL_DAILY_GOAL_MIN).coerceIn(10, 120)
        set(value) = prefs.edit().putInt(KEY_DAILY_GOAL_MIN, value.coerceIn(10, 120)).apply()

    var avgReadingCpm: Int
        get() = prefs.getInt(KEY_AVG_CPM, ColdStartSeedData.INITIAL_AVG_READING_CPM).coerceIn(60, 1800)
        set(value) = prefs.edit().putInt(KEY_AVG_CPM, value.coerceIn(60, 1800)).apply()

    /** 已采集的真实读速样本数（每段可靠的连续阅读算 1 个）。 */
    var readingSpeedSamples: Int
        get() = prefs.getInt(KEY_SPEED_SAMPLES, 0).coerceAtLeast(0)
        set(value) = prefs.edit().putInt(KEY_SPEED_SAMPLES, value.coerceAtLeast(0)).apply()

    var streakFreezeCards: Int
        get() = prefs.getInt(KEY_FREEZE_CARDS, ColdStartSeedData.INITIAL_STREAK_FREEZE_CARDS).coerceAtLeast(0)
        set(value) = prefs.edit().putInt(KEY_FREEZE_CARDS, value.coerceAtLeast(0)).apply()

    var totalPomodoros: Int
        get() = prefs.getInt(KEY_TOTAL_POMODOROS, 0).coerceAtLeast(0)
        set(value) = prefs.edit().putInt(KEY_TOTAL_POMODOROS, value.coerceAtLeast(0)).apply()

    var readerThemeName: String
        get() = prefs.getString(KEY_READER_THEME, "PAPER").orEmpty().ifBlank { "PAPER" }
        set(value) = prefs.edit().putString(KEY_READER_THEME, value).apply()

    var readerFontSizeSp: Int
        get() = prefs.getInt(KEY_READER_FONT_SP, 18).coerceIn(13, 28)
        set(value) = prefs.edit().putInt(KEY_READER_FONT_SP, value.coerceIn(13, 28)).apply()

    var readerLineHeight: Float
        get() = prefs.getFloat(KEY_READER_LINE_HEIGHT, 1.88f).coerceIn(1.4f, 2.4f)
        set(value) = prefs.edit().putFloat(KEY_READER_LINE_HEIGHT, value.coerceIn(1.4f, 2.4f)).apply()

    var readerDyslexia: Boolean
        get() = prefs.getBoolean(KEY_READER_DYSLEXIA, false)
        set(value) = prefs.edit().putBoolean(KEY_READER_DYSLEXIA, value).apply()

    var readerWarmFilter: Float
        get() = prefs.getFloat(KEY_READER_WARM_FILTER, 0f).coerceIn(0f, 0.3f)
        set(value) = prefs.edit().putFloat(KEY_READER_WARM_FILTER, value.coerceIn(0f, 0.3f)).apply()

    /** BUG-12：音量键翻页开关（默认开启，听书/白噪音播放时始终让位给系统调音量）。 */
    var readerVolumeKeyTurn: Boolean
        get() = prefs.getBoolean(KEY_READER_VOLUME_KEY_TURN, true)
        set(value) = prefs.edit().putBoolean(KEY_READER_VOLUME_KEY_TURN, value).apply()

    var initialSeedDone: Boolean
        get() = prefs.getBoolean(KEY_INITIAL_SEED_DONE, false)
        set(value) = prefs.edit().putBoolean(KEY_INITIAL_SEED_DONE, value).apply()

    fun getOrCreatePrivacySafeDeviceId(): String {
        val existing = prefs.getString(KEY_INSTALL_UUID, null)
        if (!existing.isNullOrBlank()) return existing
        val generated = "jr-and-" + UUID.randomUUID().toString().take(12)
        prefs.edit().putString(KEY_INSTALL_UUID, generated).apply()
        return generated
    }

    /**
     * 创新点六：每月自动补充 1 张连胜保护卡（上限 3 张，不虚增历史阅读记录）。
     * 首次启动只记下当月、发放初始张数（0 张），从下个自然月开始才补卡。
     */
    fun ensureMonthlyFreezeCardGrant() {
        val currentMonth = YearMonth.now().toString()
        val lastMonth = prefs.getString(KEY_LAST_FREEZE_MONTH, null)
        if (lastMonth == null) {
            prefs.edit()
                .putString(KEY_LAST_FREEZE_MONTH, currentMonth)
                .putInt(KEY_FREEZE_CARDS, ColdStartSeedData.INITIAL_STREAK_FREEZE_CARDS)
                .apply()
        } else if (lastMonth != currentMonth) {
            val nextCount = (streakFreezeCards + 1).coerceAtMost(3)
            prefs.edit()
                .putString(KEY_LAST_FREEZE_MONTH, currentMonth)
                .putInt(KEY_FREEZE_CARDS, nextCount)
                .apply()
        }
    }

    /**
     * 指数移动平均更新个人读速 (字/分钟)，与后端 User.updateReadingSpeed 公式 100% 一致
     */
    fun updateEmaReadingSpeed(sessionCpm: Int): Int {
        if (sessionCpm < 60 || sessionCpm > 1800) return avgReadingCpm
        val samples = readingSpeedSamples
        // 第一个真实样本直接替换掉 300 的初始值，之后再做平滑
        val next = if (samples == 0) {
            sessionCpm
        } else {
            Math.round(0.8 * avgReadingCpm + 0.2 * sessionCpm).toInt()
        }.coerceIn(60, 1800)
        avgReadingCpm = next
        readingSpeedSamples = samples + 1
        return next
    }

    /**
     * 消费 ShareReceiverActivity 暂存的待剪藏网页 URL 队列
     */
    fun drainPendingSharedClipUrls(): List<String> {
        if (!privacyAccepted) return emptyList()
        val clipPrefs = context.getSharedPreferences("joyread_clip_queue", Context.MODE_PRIVATE)
        val pending = clipPrefs.getStringSet("pending_urls", emptySet()).orEmpty().toList()
        if (pending.isNotEmpty()) {
            clipPrefs.edit().remove("pending_urls").apply()
        }
        return pending
    }

    fun clearAuthSessionOnly() {
        prefs.edit()
            .remove(KEY_ACCESS_TOKEN)
            .remove(KEY_REFRESH_TOKEN)
            .remove(KEY_USER_ID)
            .remove(KEY_USER_EMAIL)
            .putString(KEY_USER_NICKNAME, "本地书友")
            .apply()
    }

    /**
     * 账号注销 / 恢复出厂初始规律数据（保留隐私政策同意状态，重置一切阅读统计与令牌）
     */
    fun resetToCleanBaseline(keepPrivacyAccepted: Boolean = true) {
        val currentUrl = serverBaseUrl
        prefs.edit().clear().apply()
        privacyAccepted = keepPrivacyAccepted
        authOnboardingHandled = keepPrivacyAccepted
        serverBaseUrl = currentUrl
        dailyGoalMin = ColdStartSeedData.INITIAL_DAILY_GOAL_MIN
        avgReadingCpm = ColdStartSeedData.INITIAL_AVG_READING_CPM
        streakFreezeCards = ColdStartSeedData.INITIAL_STREAK_FREEZE_CARDS
        totalPomodoros = 0
        ensureMonthlyFreezeCardGrant()
    }

    companion object {
        private const val PREFS_FILE = "joyread_app_prefs"
        private const val KEY_PRIVACY_ACCEPTED = "privacy_accepted"
        private const val KEY_AUTH_ONBOARDING_HANDLED = "auth_onboarding_handled"
        private const val KEY_ACCESS_TOKEN = "access_token"
        private const val KEY_REFRESH_TOKEN = "refresh_token"
        private const val KEY_USER_ID = "user_id"
        private const val KEY_LAST_OWNER_USER_ID = "last_owner_user_id"
        private const val KEY_USER_EMAIL = "user_email"
        private const val KEY_USER_NICKNAME = "user_nickname"
        private const val KEY_SERVER_URL = "server_base_url"
        private const val KEY_DAILY_GOAL_MIN = "daily_goal_min"
        private const val KEY_AVG_CPM = "avg_reading_cpm"
        private const val KEY_SPEED_SAMPLES = "reading_speed_samples"
        private const val KEY_FREEZE_CARDS = "streak_freeze_cards"
        private const val KEY_LAST_FREEZE_MONTH = "last_freeze_month"
        private const val KEY_TOTAL_POMODOROS = "total_pomodoros"
        private const val KEY_READER_THEME = "reader_theme"
        private const val KEY_READER_FONT_SP = "reader_font_sp"
        private const val KEY_READER_LINE_HEIGHT = "reader_line_height"
        private const val KEY_READER_DYSLEXIA = "reader_dyslexia"
        private const val KEY_READER_WARM_FILTER = "reader_warm_filter"
        private const val KEY_READER_VOLUME_KEY_TURN = "reader_volume_key_turn"
        private const val KEY_INSTALL_UUID = "install_anonymous_uuid"
        private const val KEY_INITIAL_SEED_DONE = "initial_seed_done_v3"

        fun normalizeBaseUrl(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isBlank()) return BuildConfig.API_BASE_URL
            val withScheme = if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
                trimmed
            } else {
                // 内网与回环地址几乎都是明文 HTTP 部署（本机后端、局域网联调）。
                // 原来一律补 https://，用户填 192.168.1.5:8080 会变成 https://，
                // 与 HTTP 服务端握手失败，所有请求报 SSL 错误。
                val host = trimmed.substringBefore(':').substringBefore('/')
                if (isPrivateOrLoopbackHost(host)) "http://$trimmed" else "https://$trimmed"
            }
            return if (withScheme.endsWith("/")) withScheme else "$withScheme/"
        }

        /** 判断是否内网/回环地址：这类地址默认按 HTTP 处理。 */
        private fun isPrivateOrLoopbackHost(host: String): Boolean {
            val h = host.lowercase()
            if (h == "localhost" || h == "127.0.0.1" || h == "10.0.2.2") return true
            if (h.startsWith("10.") || h.startsWith("192.168.")) return true
            // 172.16.0.0 – 172.31.255.255
            if (h.startsWith("172.")) {
                val second = h.removePrefix("172.").substringBefore('.').toIntOrNull()
                if (second != null && second in 16..31) return true
            }
            return false
        }
    }
}
