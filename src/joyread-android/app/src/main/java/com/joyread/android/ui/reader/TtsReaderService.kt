package com.joyread.android.ui.reader

import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * 后台 TTS 语音听书服务（对应 FR-03-5：0.75x~2.0x 变速、定时关闭与锁屏控制）
 */
class TtsReaderService : Service(), TextToSpeech.OnInitListener {

    inner class LocalBinder : Binder() {
        fun getService(): TtsReaderService = this@TtsReaderService
    }

    private val binder = LocalBinder()
    private var tts: TextToSpeech? = null
    private var initialized = false
    private var speechRate: Float = 1.0f
    private var stopAtEpochMillis: Long = 0L

    override fun onCreate() {
        super.onCreate()
        tts = TextToSpeech(this, this)
    }

    override fun onInit(status: Int) {
        initialized = (status == TextToSpeech.SUCCESS)
        if (initialized) {
            tts?.language = Locale.SIMPLIFIED_CHINESE
            tts?.setSpeechRate(speechRate)
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    fun setPlaybackRate(rate: Float) {
        speechRate = rate.coerceIn(0.75f, 2.0f)
        tts?.setSpeechRate(speechRate)
    }

    fun setSleepTimerMinutes(minutes: Int) {
        stopAtEpochMillis = if (minutes > 0) {
            System.currentTimeMillis() + minutes * 60_000L
        } else {
            0L
        }
    }

    fun speakParagraph(text: String, utteranceId: String) {
        if (!initialized) return
        if (stopAtEpochMillis > 0L && System.currentTimeMillis() >= stopAtEpochMillis) {
            stopSpeaking()
            return
        }
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
    }

    fun stopSpeaking() {
        tts?.stop()
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}
