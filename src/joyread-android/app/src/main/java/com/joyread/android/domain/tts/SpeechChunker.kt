package com.joyread.android.domain.tts

/**
 * 听书文本切分（BUG-05）。
 *
 * Android 的 TextToSpeech.speak() 单次输入有长度上限（getMaxSpeechInputLength()，通常约 4000 字符），
 * 中文小说一章常见 3000–10000 字，整章一次性交给系统会直接返回错误，用户听不到任何声音。
 * 这里把整章切成不超过上限的片段，优先在句末标点处断开，避免一句话被硬切两半。
 *
 * 放在独立的纯 Kotlin 对象里，方便单元测试覆盖切分边界。
 */
object SpeechChunker {

    private const val SENTENCE_END = "。！？；\n.!?;"

    fun split(text: String, maxLength: Int): List<String> {
        if (text.isBlank()) return emptyList()
        val limit = maxLength.coerceAtLeast(50)
        if (text.length <= limit) return listOf(text)

        val chunks = mutableListOf<String>()
        val buffer = StringBuilder()
        for (ch in text) {
            buffer.append(ch)
            val sentenceEnd = SENTENCE_END.indexOf(ch) >= 0
            // 达到上限必须切；或者已经攒够一半且正好遇到句末，就顺势切开
            if (buffer.length >= limit || (sentenceEnd && buffer.length >= limit / 2)) {
                chunks.add(buffer.toString())
                buffer.setLength(0)
            }
        }
        if (buffer.isNotEmpty()) chunks.add(buffer.toString())
        return chunks.filter { it.isNotBlank() }
    }
}
