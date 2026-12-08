package com.joyread.android.domain.sm2

import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Android 离线 SM-2 间隔重复算法（与后端 Java Sm2Scheduler 及 Web 端完全对齐）
 * quality 评分：1(忘记), 2(困难), 3(良好), 4(掌握) -> 映射至标准 SM-2 评分 0..5
 */
object Sm2Scheduler {

    data class ScheduleResult(
        val easinessFactor: Double,
        val intervalDays: Int,
        val repetitions: Int
    )

    fun calculateNext(
        currentEf: Double,
        currentIntervalDays: Int,
        currentRepetitions: Int,
        uiQuality: Int
    ): ScheduleResult {
        require(uiQuality in 1..4) { "SM-2 quality must be within 1..4" }
        val q = when (uiQuality) {
            1 -> 1
            2 -> 3
            3 -> 4
            else -> 5
        }

        val rawEf = currentEf + (0.1 - (5 - q) * (0.08 + (5 - q) * 0.02))
        val nextEf = max(1.3, (rawEf * 100.0).roundToInt() / 100.0)

        return if (q < 3) {
            ScheduleResult(easinessFactor = nextEf, intervalDays = 1, repetitions = 0)
        } else {
            val nextReps = currentRepetitions + 1
            val nextInterval = when (nextReps) {
                1 -> 1
                2 -> 6
                else -> max(1, (currentIntervalDays * nextEf).roundToInt())
            }
            ScheduleResult(
                easinessFactor = nextEf,
                intervalDays = nextInterval,
                repetitions = nextReps
            )
        }
    }
}
