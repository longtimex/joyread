package com.joyread.android

import com.joyread.android.domain.sm2.Sm2Scheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * L3：SM-2 共享测试向量。
 *
 * 和服务端 `Sm2VectorSuite.java` 读同一份 `doc/testdata/sm2-vectors.txt`，
 * 任何一端改了调度公式，这一端就会失败 —— 避免出现
 * 「手机上复习过的卡片，在 Web 端到期时间对不上」。
 */
class Sm2VectorsTest {

    @Test
    fun `client scheduler matches shared vectors`() {
        val file = resolveVectorsFile()
        val cases = file.readLines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .map { line ->
                val parts = line.split(",").map { it.trim() }
                require(parts.size == 7) { "向量格式错误：$line" }
                parts.map { it.toDouble() }
            }

        assertTrue("向量文件里至少要有一条用例", cases.isNotEmpty())

        for ((index, v) in cases.withIndex()) {
            val ef = v[0]
            val interval = v[1].toInt()
            val reps = v[2].toInt()
            val rating = v[3].toInt()
            val expectedEf = v[4]
            val expectedInterval = v[5].toInt()
            val expectedReps = v[6].toInt()

            val result = Sm2Scheduler.calculateNext(ef, interval, reps, rating)
            val label = "第 ${index + 1} 条向量 (ef=$ef, interval=$interval, reps=$reps, rating=$rating)"

            assertEquals("$label 的 EF 不一致", expectedEf, result.easinessFactor, 0.001)
            assertEquals("$label 的间隔天数不一致", expectedInterval, result.intervalDays)
            assertEquals("$label 的连续次数不一致", expectedReps, result.repetitions)
        }
    }

    @Test
    fun `rating outside 1 to 4 is rejected`() {
        val rejected = runCatching { Sm2Scheduler.calculateNext(2.5, 1, 1, 5) }.isFailure
        assertTrue("越界评分必须被拒绝", rejected)
    }

    /** 单元测试工作目录是模块目录，同时兼容从仓库根目录执行。 */
    private fun resolveVectorsFile(): File {
        val candidates = listOf(
            File("../../doc/testdata/sm2-vectors.txt"),
            File("doc/testdata/sm2-vectors.txt"),
            File("../../../doc/testdata/sm2-vectors.txt")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("找不到 doc/testdata/sm2-vectors.txt，请确认共享向量文件已提交")
    }
}
