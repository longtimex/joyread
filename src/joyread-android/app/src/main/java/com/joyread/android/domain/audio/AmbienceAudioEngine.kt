package com.joyread.android.domain.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * Android 本地零流量专注白噪音实时合成引擎（对应创新点六：4 组本地专注白噪音，与锁屏 TTS 智能互斥）
 * 采用 22.05kHz 16-bit PCM 软滤波实时生成，无需打包大体积音频文件，100% 离线流畅播放。
 */
enum class AmbiencePreset(val label: String, val subtitle: String) {
    NONE("关闭", "安静阅读"),
    RAIN("江南春雨", "细雨落檐 · 粉红噪波"),
    FIREPLACE("深夜壁炉", "暖木微噼 · 布朗低频"),
    FOREST("松林微风", "松涛起伏 · 呼吸调制"),
    STUDY("静谧书咖", "柔和暖调 · 屏蔽杂音")
}

class AmbienceAudioEngine {
    @Volatile
    private var activePreset: AmbiencePreset = AmbiencePreset.NONE

    @Volatile
    private var running: Boolean = false
    private var workerThread: Thread? = null

    fun currentPreset(): AmbiencePreset = activePreset

    @Synchronized
    fun play(preset: AmbiencePreset) {
        if (preset == AmbiencePreset.NONE) {
            stop()
            return
        }
        if (running && activePreset == preset) return
        stop()

        activePreset = preset
        running = true
        workerThread = Thread({
            streamLoop(preset)
        }, "JoyRead-Ambience-PCM").apply {
            isDaemon = true
            start()
        }
    }

    @Synchronized
    fun stop() {
        running = false
        activePreset = AmbiencePreset.NONE
        workerThread?.interrupt()
        workerThread = null
    }

    private fun streamLoop(preset: AmbiencePreset) {
        val sampleRate = 22050
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (_: Exception) {
            return
        }

        val frameSamples = 1024
        val pcm = ShortArray(frameSamples)
        var b0 = 0.0
        var b1 = 0.0
        var b2 = 0.0
        var brown = 0.0
        var dropEnv = 0.0
        var phase = 0.0
        val twoPiOverSr = (2.0 * PI) / sampleRate

        try {
            track.play()
            while (running && !Thread.currentThread().isInterrupted) {
                for (i in 0 until frameSamples) {
                    val white = Random.nextDouble(-1.0, 1.0)
                    // Voss-McCartney 简化三阶粉红滤波
                    b0 = 0.99765 * b0 + white * 0.0990460
                    b1 = 0.96300 * b1 + white * 0.2965164
                    b2 = 0.57000 * b2 + white * 1.0526913
                    val pink = (b0 + b1 + b2 + white * 0.1848) * 0.16

                    brown = ((brown + 0.02 * white) / 1.02).coerceIn(-1.0, 1.0)

                    val sample: Double = when (preset) {
                        AmbiencePreset.RAIN -> {
                            if (Random.nextDouble() < 0.0008) dropEnv = Random.nextDouble(0.12, 0.28)
                            dropEnv *= 0.985
                            (pink * 0.32 + dropEnv * white * 0.45)
                        }
                        AmbiencePreset.FIREPLACE -> {
                            if (Random.nextDouble() < 0.00045) dropEnv = Random.nextDouble(0.18, 0.35)
                            dropEnv *= 0.97
                            (brown * 0.55 + dropEnv * white * 0.35)
                        }
                        AmbiencePreset.FOREST -> {
                            phase += twoPiOverSr * 0.14
                            val swell = 0.55 + 0.35 * sin(phase)
                            pink * 0.30 * swell
                        }
                        AmbiencePreset.STUDY -> {
                            (brown * 0.38 + pink * 0.12)
                        }
                        AmbiencePreset.NONE -> 0.0
                    }

                    pcm[i] = (sample.coerceIn(-0.85, 0.85) * Short.MAX_VALUE).toInt().toShort()
                }
                track.write(pcm, 0, frameSamples)
            }
        } catch (_: Exception) {
            // AudioTrack interrupted safely on stop
        } finally {
            try {
                track.stop()
            } catch (_: Exception) {
            }
            track.release()
        }
    }
}
