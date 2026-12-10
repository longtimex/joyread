package com.joyread.android.ui.reader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.joyread.android.R
import com.joyread.android.domain.tts.SpeechChunker
import java.util.Locale

/**
 * 后台 TTS 语音听书前台服务（对应 FR-03-5：0.75x~2.0x 变速、定时自动停止与媒体播放前台通知）
 *
 * BUG-05 修复要点：
 * - Android 的 TextToSpeech.speak() 有单次长度上限（getMaxSpeechInputLength()，通常约 4000 字符），
 *   中文小说一章常有 3000–10000 字，超过上限时 speak() 直接返回错误，用户一点声音都听不到；
 * - 因此先把整章按句号/问号/换行切成不超过上限的片段，依次 QUEUE_ADD；
 * - 注册 UtteranceProgressListener，最后一段读完回调 onChapterFinished 自动续读下一章，
 *   出错时回调 onSpeechError，让界面把播放按钮复位。
 */
class TtsReaderService : Service(), TextToSpeech.OnInitListener {

    inner class LocalBinder : Binder() {
        fun getService(): TtsReaderService = this@TtsReaderService
    }

    /** 本章最后一段读完（用于自动续读下一章）。回调在主线程。 */
    var onChapterFinished: (() -> Unit)? = null

    /** 朗读出错（例如引擎缺少语音数据）。回调在主线程。 */
    var onSpeechError: ((Int) -> Unit)? = null

    private val binder = LocalBinder()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var initialized = false
    private var speechRate: Float = 1.0f
    private var stopAtEpochMillis: Long = 0L
    private var pendingUtterance: Pair<String, String>? = null
    private var currentUtterancePrefix: String = ""
    private var lastChunkIndex: Int = -1
    private var speaking = false

    // ==================== D2：音频焦点 / 拔耳机 / 锁屏媒体控制 ====================

    private val audioManager by lazy { getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    private var audioFocusRequest: AudioFocusRequest? = null
    private var hasAudioFocus = false

    /** 上次朗读的文本，用于「暂停后继续」和锁屏播放键。 */
    private var lastSpokenText: String? = null
    private var lastSpokenUtteranceId: String? = null
    private var pausedByFocusLoss = false

    private var mediaSession: MediaSessionCompat? = null

    /**
     * 拔耳机 / 断开蓝牙时暂停。系统会发 ACTION_AUDIO_BECOMING_NOISY，
     * 不处理的话会继续从扬声器外放，在公共场合很尴尬。
     */
    private val becomingNoisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                pauseSpeaking()
            }
        }
    }

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                if (speaking) {
                    pausedByFocusLoss = true
                    pauseSpeaking()
                }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                // 不自动恢复：用户可能正在开会，让他自己点继续
                pausedByFocusLoss = false
            }
        }
    }

    private fun requestAudioFocus(): Boolean {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val request = audioFocusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener(audioFocusListener)
            .setWillPauseWhenDucked(true)
            .build()
            .also { audioFocusRequest = it }
        hasAudioFocus = audioManager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        return hasAudioFocus
    }

    private fun abandonAudioFocus() {
        if (!hasAudioFocus) return
        audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        hasAudioFocus = false
    }

    private fun updatePlaybackState() {
        val state = if (speaking) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED
        mediaSession?.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or
                        PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or
                        PlaybackStateCompat.ACTION_STOP
                )
                .setState(state, PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, speechRate)
                .build()
        )
    }

    private fun setupMediaSession() {
        mediaSession = MediaSessionCompat(this, "JoyReadTts").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() = resumeSpeaking()
                override fun onPause() = pauseSpeaking()
                override fun onStop() {
                    stopSpeaking()
                    stopSelf()
                }
            })
            isActive = true
        }
    }

    private val sleepStopRunnable = Runnable {
        stopSpeaking()
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    /** 初始化失败标记：TTS 引擎缺失、通知渠道被禁用等，避免后续 onStartCommand 继续跑。 */
    private var initFailed = false

    override fun onCreate() {
        super.onCreate()
        try {
            ensureNotificationChannel()
            setupMediaSession()
            // D2：监听拔耳机（Android 13+ 需要显式声明不导出）
            runCatching {
                ContextCompat.registerReceiver(
                    this,
                    becomingNoisyReceiver,
                    IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
            }
            tts = TextToSpeech(this, this)
        } catch (e: Throwable) {
            // TextToSpeech 在部分设备上会因引擎缺失直接抛异常；
            // onCreate 抛出的异常会冒到系统，直接崩掉整个应用
            android.util.Log.e("TtsReaderService", "听书服务初始化失败", e)
            initFailed = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (initFailed) {
            // 服务是经 startForegroundService 拉起的：系统要求必须调用一次 startForeground，
            // 直接 stopSelf 会触发 RemoteServiceException（"did not then call Service.startForeground()"），
            // 这个异常应用层无法捕获，表现为在没有可用 TTS 引擎的机型上点「开始朗读」就闪退。
            // 所以即使初始化失败，也要先进入一次前台，再立刻退出。
            enterForegroundThenStop()
            return START_NOT_STICKY
        }
        // D2：通知栏/锁屏上的按钮通过显式 Intent 回到这里
        when (intent?.action) {
            ACTION_TOGGLE -> {
                if (speaking) pauseSpeaking() else resumeSpeaking()
            }
            ACTION_STOP -> {
                stopSpeaking()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }
        // 通知渠道不存在时 startForeground 会报 "Bad notification for startForeground"，
        // 同样是应用层接不住的致命异常；createNotificationChannel 可重复调用，这里再确保一次
        runCatching { ensureNotificationChannel() }
        val notification = buildNotification()
        // Android 12+ 后台启动前台服务受限、14+ 对 mediaPlayback 类型有额外校验，
        // 失败时系统会抛 SecurityException / ForegroundServiceStartNotAllowedException。
        // 未捕获会直接崩掉应用，这里降级为停止自身。
        val foregroundOk = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }.onFailure { e ->
            android.util.Log.e("TtsReaderService", "startForeground 失败", e)
        }.isSuccess
        if (!foregroundOk) {
            runCatching { stopSelf() }
            return START_NOT_STICKY
        }
        return START_NOT_STICKY
    }

    /** 初始化失败时的降级路径：满足「必须调用 startForeground」的系统约束后立即退出。 */
    private fun enterForegroundThenStop() {
        runCatching { ensureNotificationChannel() }
        runCatching {
            val notification = NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("悦读云语音听书")
                .setContentText("语音引擎不可用，请检查系统 TTS 语音包")
                .setSmallIcon(R.drawable.ic_joyread_notif)
                .build()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }.onFailure { e -> android.util.Log.e("TtsReaderService", "降级进入前台失败", e) }
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        runCatching { stopSelf() }
        // 让阅读器把「朗读」按钮复位并提示用户，而不是一直显示在播放却没有声音
        mainHandler.post { onSpeechError?.invoke(TextToSpeech.ERROR) }
    }

    override fun onInit(status: Int) {
        initialized = (status == TextToSpeech.SUCCESS)
        if (!initialized) return
        val langResult = tts?.setLanguage(Locale.SIMPLIFIED_CHINESE)
        if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts?.setLanguage(Locale.getDefault())
        }
        tts?.setSpeechRate(speechRate)
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                speaking = true
            }

            override fun onDone(utteranceId: String?) {
                val id = utteranceId ?: return
                if (!id.startsWith(currentUtterancePrefix)) return
                val chunkIndex = id.substringAfterLast('#').toIntOrNull() ?: return
                if (chunkIndex >= lastChunkIndex) {
                    speaking = false
                    abandonAudioFocus()
                    updatePlaybackState()
                    refreshNotification()
                    mainHandler.post { onChapterFinished?.invoke() }
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                speaking = false
                mainHandler.post { onSpeechError?.invoke(TextToSpeech.ERROR) }
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                speaking = false
                mainHandler.post { onSpeechError?.invoke(errorCode) }
            }
        })
        pendingUtterance?.let { (text, id) ->
            pendingUtterance = null
            speakParagraph(text, id)
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    fun isSpeaking(): Boolean = speaking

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
        // D2：播放前先拿音频焦点，否则会和音乐/导航抢声音
        requestAudioFocus()
        lastSpokenText = text
        lastSpokenUtteranceId = utteranceId
        pausedByFocusLoss = false
        if (!initialized) {
            pendingUtterance = text to utteranceId
            return
        }
        if (stopAtEpochMillis > 0L && System.currentTimeMillis() >= stopAtEpochMillis) {
            stopSpeaking()
            return
        }
        val maxChunk = (TextToSpeech.getMaxSpeechInputLength() - 120).coerceAtLeast(400)
        val chunks = SpeechChunker.split(text, maxChunk)
        if (chunks.isEmpty()) return

        currentUtterancePrefix = utteranceId
        lastChunkIndex = chunks.size - 1
        speaking = true
        updatePlaybackState()
        refreshNotification()
        for ((index, part) in chunks.withIndex()) {
            val queueMode = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val result = tts?.speak(part, queueMode, null, "$utteranceId#$index")
            if (result == TextToSpeech.ERROR) {
                speaking = false
                onSpeechError?.invoke(TextToSpeech.ERROR)
                return
            }
        }
    }

    fun stopSpeaking() {
        pendingUtterance = null
        speaking = false
        lastChunkIndex = -1
        mainHandler.removeCallbacks(sleepStopRunnable)
        tts?.stop()
        // D2：停下来就释放音频焦点，别一直占着
        abandonAudioFocus()
        updatePlaybackState()
        refreshNotification()
    }

    /** D2：暂停（保留最后一段文本，供 resumeSpeaking 续读）。 */
    fun pauseSpeaking() {
        if (!speaking) return
        speaking = false
        tts?.stop()
        abandonAudioFocus()
        updatePlaybackState()
        refreshNotification()
    }

    /** D2：从暂停处继续（重新朗读当前段落）。 */
    fun resumeSpeaking() {
        val text = lastSpokenText ?: return
        val utteranceId = lastSpokenUtteranceId ?: "resume"
        if (!initialized) {
            pendingUtterance = text to utteranceId
            return
        }
        if (!requestAudioFocus()) return
        speakParagraph(text, utteranceId)
    }

    override fun onDestroy() {
        stopSpeaking()
        runCatching { unregisterReceiver(becomingNoisyReceiver) }
        mediaSession?.isActive = false
        mediaSession?.release()
        mediaSession = null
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
        val toggleAction = if (speaking) {
            NotificationCompat.Action(
                android.R.drawable.ic_media_pause,
                "暂停",
                PendingIntent.getService(
                    this, 1,
                    Intent(this, TtsReaderService::class.java).setAction(ACTION_TOGGLE),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
        } else {
            NotificationCompat.Action(
                android.R.drawable.ic_media_play,
                "继续",
                PendingIntent.getService(
                    this, 1,
                    Intent(this, TtsReaderService::class.java).setAction(ACTION_TOGGLE),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
        }
        val stopAction = NotificationCompat.Action(
            android.R.drawable.ic_menu_close_clear_cancel,
            "停止",
            PendingIntent.getService(
                this, 2,
                Intent(this, TtsReaderService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("悦读云语音听书")
            .setContentText(if (speaking) "正在后台朗读当前章节（${speechRate}x）" else "已暂停")
            .setSmallIcon(R.drawable.ic_joyread_notif)
            .setOngoing(speaking)
            .setOnlyAlertOnce(true)
            .addAction(toggleAction)
            .addAction(stopAction)

        // D2：MediaStyle 让锁屏和蓝牙设备能显示/控制播放
        mediaSession?.sessionToken?.let { token ->
            builder.setStyle(
                androidx.media.app.NotificationCompat.MediaStyle()
                    .setMediaSession(token)
                    .setShowActionsInCompactView(0)
            )
        }
        return builder.build()
    }

    private fun refreshNotification() {
        runCatching {
            val manager = getSystemService(NotificationManager::class.java)
            manager?.notify(NOTIFICATION_ID, buildNotification())
        }
    }

    companion object {
        private const val CHANNEL_ID = "joyread_tts_playback"
        private const val NOTIFICATION_ID = 3001
        const val ACTION_TOGGLE = "com.joyread.android.tts.TOGGLE"
        const val ACTION_STOP = "com.joyread.android.tts.STOP"
    }
}
