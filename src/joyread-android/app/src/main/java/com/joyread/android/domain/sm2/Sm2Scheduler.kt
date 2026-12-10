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
        // 越界评分必须被拒绝（Sm2VectorsTest.rating outside 1 to 4 is rejected 是契约）。
        // 调用侧 ReviewScreen 传入前已 coerceIn，正常路径不会触发这里。
        require(uiQuality in 1..4) { "SM-2 quality must be within 1..4" }
        val q = when (uiQuality) {
            1 -> 1
            2 -> 3
            3 -> 4
            else -> 5
        }

        if (q < 3) {
            // 与后端 Sm2Scheduler.java 保持 100% 一致：遗忘时不修改 EF，仅重置 repetitions=0 与 interval=1
            return ScheduleResult(
                easinessFactor = max(1.3, (currentEf * 100.0).roundToInt() / 100.0),
                intervalDays = 1,
                repetitions = 0
            )
        }

        val nextReps = currentRepetitions + 1
        val nextInterval = when (nextReps) {
            1 -> 1
            2 -> 6
            else -> max(1, (currentIntervalDays * currentEf).roundToInt())
        }
        val rawEf = currentEf + (0.1 - (5 - q) * (0.08 + (5 - q) * 0.02))
        val nextEf = max(1.3, (rawEf * 100.0).roundToInt() / 100.0)

        return ScheduleResult(
            easinessFactor = nextEf,
            intervalDays = nextInterval,
            repetitions = nextReps
        )
    }
}
