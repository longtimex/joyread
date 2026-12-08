package com.joyread.android.domain.focus

/**
 * Android 端沉浸式阅读番茄钟状态机（与 Web 端 PomodoroTimerEngine 保持同构，支持 5~90 分钟专注计时）
 */
class PomodoroTimerEngine(initialFocusMinutes: Int = 25) {

    enum class Phase { IDLE, FOCUS, PAUSED, COMPLETED }

    data class Snapshot(
        val phase: Phase,
        val focusMinutes: Int,
        val remainingSeconds: Int,
        val progressPct: Int,
        val formattedTime: String
    )

    private var focusMinutes: Int = initialFocusMinutes.coerceIn(5, 90)
    private var remainingSeconds: Int = focusMinutes * 60
    private var phase: Phase = Phase.IDLE

    fun snapshot(): Snapshot {
        val total = focusMinutes * 60
        val done = (total - remainingSeconds).coerceAtLeast(0)
        val pct = if (total > 0) ((done * 100) / total).coerceIn(0, 100) else 0
        val mm = (remainingSeconds / 60).toString().padStart(2, '0')
        val ss = (remainingSeconds % 60).toString().padStart(2, '0')
        return Snapshot(phase, focusMinutes, remainingSeconds, pct, "$mm:$ss")
    }

    fun start(): Snapshot {
        if (phase == Phase.COMPLETED || remainingSeconds <= 0) {
            remainingSeconds = focusMinutes * 60
        }
        phase = Phase.FOCUS
        return snapshot()
    }

    fun pause(): Snapshot {
        if (phase == Phase.FOCUS) phase = Phase.PAUSED
        return snapshot()
    }

    fun reset(newMinutes: Int? = null): Snapshot {
        if (newMinutes != null) focusMinutes = newMinutes.coerceIn(5, 90)
        remainingSeconds = focusMinutes * 60
        phase = Phase.IDLE
        return snapshot()
    }

    fun tick(deltaSeconds: Int = 1): Pair<Boolean, Snapshot> {
        if (phase != Phase.FOCUS) return false to snapshot()
        remainingSeconds = (remainingSeconds - deltaSeconds.coerceAtLeast(1)).coerceAtLeast(0)
        if (remainingSeconds == 0) {
            phase = Phase.COMPLETED
            return true to snapshot()
        }
        return false to snapshot()
    }
}
