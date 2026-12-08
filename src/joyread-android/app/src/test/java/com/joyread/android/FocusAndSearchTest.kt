package com.joyread.android

import com.joyread.android.domain.focus.PomodoroTimerEngine
import com.joyread.android.domain.search.InBookSearcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Android 端番茄专注计时器与离线书内全章节检索单元测试（AT-05 ~ AT-06）
 */
class FocusAndSearchTest {

    @Test
    fun `AT-05 pomodoro timer enforces focus range, pause and completion callback`() {
        val engine = PomodoroTimerEngine(initialFocusMinutes = 1) // 低于5分钟下限应钳制为5分钟
        assertEquals(5, engine.snapshot().focusMinutes)
        assertEquals("05:00", engine.snapshot().formattedTime)

        engine.start()
        val (doneMid, midSnap) = engine.tick(120)
        assertFalse(doneMid)
        assertEquals("03:00", midSnap.formattedTime)
        assertEquals(40, midSnap.progressPct)

        engine.pause()
        val (_, pausedSnap) = engine.tick(60)
        assertEquals("03:00", pausedSnap.formattedTime)

        engine.start()
        val (doneEnd, endSnap) = engine.tick(180)
        assertTrue(doneEnd)
        assertEquals(PomodoroTimerEngine.Phase.COMPLETED, endSnap.phase)
        assertEquals(100, endSnap.progressPct)
    }

    @Test
    fun `AT-06 in-book searcher extracts case-insensitive hits and highlighted snippets`() {
        val docs = listOf(
            InBookSearcher.ChapterDoc(1, "第1章 架构总览", "epubcfi(/6/2[ch01]!/4/2/1:0)", "悦读云采用 Offline-First 离线优先架构，保证断网也能流畅阅读。"),
            InBookSearcher.ChapterDoc(2, "第2章 同步协议", "epubcfi(/6/4[ch02]!/4/2/1:0)", "当网络恢复后，Offline 队列自动幂等重放，避免数据冲突。")
        )
        val hits = InBookSearcher.search(docs, "offline")
        assertEquals(2, hits.size)
        assertEquals(1, hits[0].matchCount)
        assertTrue(hits[0].snippet.contains("【Offline】"))
        assertEquals(2, hits[1].chapterIndex)
    }
}
