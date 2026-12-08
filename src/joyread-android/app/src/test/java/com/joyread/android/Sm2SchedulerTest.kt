package com.joyread.android

import com.joyread.android.domain.sm2.Sm2Scheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Android 端 SM-2 算法与跨端一致性单元测试（AT-01 ~ AT-02）
 */
class Sm2SchedulerTest {

    @Test
    fun `AT-01 SM-2 normal mastery progression matches server and web`() {
        val r1 = Sm2Scheduler.calculateNext(2.5, 0, 0, 4)
        assertEquals(1, r1.intervalDays)
        assertEquals(1, r1.repetitions)
        assertEquals(2.6, r1.easinessFactor, 0.001)

        val r2 = Sm2Scheduler.calculateNext(r1.easinessFactor, r1.intervalDays, r1.repetitions, 4)
        assertEquals(6, r2.intervalDays)
        assertEquals(2, r2.repetitions)

        val r3 = Sm2Scheduler.calculateNext(r2.easinessFactor, r2.intervalDays, r2.repetitions, 3)
        assertEquals(16, r3.intervalDays)
        assertEquals(3, r3.repetitions)

        // 验证 reps>=3 使用更新前 EF 计算间隔（与服务端 Sm2Scheduler.java 100% 对齐）
        val r3Mastery = Sm2Scheduler.calculateNext(2.7, 6, 2, 4)
        assertEquals(16, r3Mastery.intervalDays)
        assertEquals(2.8, r3Mastery.easinessFactor, 0.001)

        val r3Hard = Sm2Scheduler.calculateNext(2.7, 6, 2, 2)
        assertEquals(16, r3Hard.intervalDays)
        assertEquals(2.56, r3Hard.easinessFactor, 0.001)
    }

    @Test
    fun `AT-02 SM-2 forget resets repetitions and enforces EF floor 1_3`() {
        val r = Sm2Scheduler.calculateNext(1.35, 24, 5, 1)
        assertEquals(0, r.repetitions)
        assertEquals(1, r.intervalDays)
        assertEquals(1.35, r.easinessFactor, 0.001)
        assertTrue(r.easinessFactor >= 1.3)
    }
}
