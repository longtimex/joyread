package com.joyread.android

import com.joyread.android.domain.tts.SpeechChunker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 听书分段单元测试（BUG-05 回归）：
 * 章节长度超过 TextToSpeech 单次上限时必须被切成多段，且不能把句子切碎。
 */
class SpeechChunkerTest {

    @Test
    fun `short text stays in one chunk`() {
        val text = "这一章很短，一次就能读完。"
        val chunks = SpeechChunker.split(text, 4000)
        assertEquals(1, chunks.size)
        assertEquals(text, chunks[0])
    }

    @Test
    fun `long chapter is split under the limit and keeps every character`() {
        val sentence = "这是一句用于测试的中文长句，长度大约二十来个字。"
        val text = sentence.repeat(500) // 约 1.2 万字，远超 TTS 单次上限
        val limit = 3000

        val chunks = SpeechChunker.split(text, limit)

        assertTrue("长章节必须被切分", chunks.size > 1)
        assertTrue("每段都不能超过上限", chunks.all { it.length <= limit })
        assertEquals("切分不能丢字", text, chunks.joinToString(""))
    }

    @Test
    fun `prefers sentence boundaries instead of hard cutting`() {
        val text = "第一句话结束了。" + "第二句也没有标点问题。".repeat(300)
        val chunks = SpeechChunker.split(text, 1000)
        // 除最后一段外，其余片段应以句末标点结尾
        chunks.dropLast(1).forEach { assertTrue("片段应以句末标点结束：${it.takeLast(8)}", it.last() == '。') }
    }

    @Test
    fun `single very long sentence without punctuation still gets cut`() {
        val text = "无".repeat(9000)
        val chunks = SpeechChunker.split(text, 2000)
        assertEquals(5, chunks.size)
        assertTrue(chunks.all { it.length <= 2000 })
    }

    @Test
    fun `blank text produces no chunk`() {
        assertTrue(SpeechChunker.split("   \n  ", 4000).isEmpty())
    }
}
