package com.joyread.android.ui.reader

import androidx.compose.ui.graphics.Color

/**
 * 阅读器五套纸感与护眼主题（宣纸米白 / 纯净日间 / 古典羊皮 / 竹青护眼 / OLED 纯黑）
 */
enum class AndroidReaderTheme(
    val label: String,
    val bgHex: String,
    val fgHex: String,
    val swatchColor: Color,
    val chromeBg: Color,
    val chromeFg: Color
) {
    PAPER(
        label = "宣纸米白",
        bgHex = "#FAF7F0",
        fgHex = "#2C241E",
        swatchColor = Color(0xFFFAF7F0),
        chromeBg = Color(0xFFFDFBF7),
        chromeFg = Color(0xFF231D18)
    ),
    DAY(
        label = "纯净日间",
        bgHex = "#FFFFFF",
        fgHex = "#0F172A",
        swatchColor = Color(0xFFFFFFFF),
        chromeBg = Color(0xFFFFFFFF),
        chromeFg = Color(0xFF0F172A)
    ),
    SEPIA(
        label = "古典羊皮",
        bgHex = "#F4EBD0",
        fgHex = "#3B2F23",
        swatchColor = Color(0xFFF4EBD0),
        chromeBg = Color(0xFFF7F0DC),
        chromeFg = Color(0xFF3B2F23)
    ),
    BAMBOO(
        label = "竹青护眼",
        bgHex = "#E8F3EA",
        fgHex = "#1E2E24",
        swatchColor = Color(0xFFE8F3EA),
        chromeBg = Color(0xFFF0F8F1),
        chromeFg = Color(0xFF1B2B21)
    ),
    OLED(
        label = "OLED 纯黑",
        bgHex = "#000000",
        fgHex = "#D1D5DB",
        swatchColor = Color(0xFF0B0F17),
        chromeBg = Color(0xFF121822),
        chromeFg = Color(0xFFE5E7EB)
    );

    companion object {
        fun fromName(name: String): AndroidReaderTheme =
            entries.find { it.name.equals(name, ignoreCase = true) } ?: PAPER
    }
}
