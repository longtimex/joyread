package com.joyread.android.ui.reader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.tts.TextToSpeech
import com.joyread.android.R
import java.util.Locale

/**
 * 后台 TTS 语音听书前台服务（对应 FR-03-5：0.75x~2.0x 变速、定时自动停止与媒体播放前台通知）
 */
class TtsReaderService : Service(), TextToSpeech.OnInitListener {

    inner class LocalBinder : Binder() {
        fun getService(): TtsReaderService = this@TtsReaderService
    }

    private val binder = LocalBinder()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var initialized = false
    private var speechRate: Float = 1.0f
    private var stopAtEpochMillis: Long = 0L
    private var pendingUtterance: Pair<String, String>? = null
    private val sleepStopRunnable = Runnable {
        stopSpeaking()
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
        tts = TextToSpeech(this, this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        return START_NOT_STICKY
    }

    override fun onInit(status: Int) {
        initialized = (status == TextToSpeech.SUCCESS)
        if (initialized) {
            val langResult = tts?.setLanguage(Locale.SIMPLIFIED_CHINESE)
            if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts?.setLanguage(Locale.getDefault())
            }
            tts?.setSpeechRate(speechRate)
            pendingUtterance?.let { (text, id) ->
                pendingUtterance = null
                speakParagraph(text, id)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    fun setPlaybackRate(rate: Float) {
        speechRate = rate.coerceIn(0.75f, 2.0f)
        tts?.setSpeechRate(speechRate)
    }

    fun setSleepTimerMinutes(minutes: Int) {
        mainHandler.removeCallbacks(sleepStopRunnable)
        if (minutes > 0) {
            val delayMs = minutes * 60_000L
            stopAtEpochMillis = System.currentTimeMillis() + delayMs
            mainHandler.postDelayed(sleepStopRunnable, delayMs)
        } else {
            stopAtEpochMillis = 0L
        }
    }

    fun speakParagraph(text: String, utteranceId: String) {
        if (text.isBlank()) return
        if (!initialized) {
            pendingUtterance = text to utteranceId
            return
        }
        if (stopAtEpochMillis > 0L && System.currentTimeMillis() >= stopAtEpochMillis) {
            stopSpeaking()
            return
        }
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
    }

    fun stopSpeaking() {
        pendingUtterance = null
        mainHandler.removeCallbacks(sleepStopRunnable)
        tts?.stop()
    }

    override fun onDestroy() {
        stopSpeaking()
        tts?.shutdown()
        super.onDestroy()
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "悦读云语音听书",
            NotificationManager.IMPORTANCE_LOW
        )
        manager?.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("悦读云语音听书")
            .setContentText("正在后台朗读当前章节（${speechRate}x）")
            .setSmallIcon(R.drawable.ic_joyread_notif)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "joyread_tts_playback"
        private const val NOTIFICATION_ID = 3001
    }
}
