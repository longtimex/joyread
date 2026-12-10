package com.joyread.android.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

/**
 * D7：设计规范里的「尺度」层。
 *
 * 之前各处直接写 `16.dp` / `RoundedCornerShape(22.dp)`，同一个视觉层级在不同页面
 * 出现了 14/16/18 三种间距、18/20/22 三种圆角。这里把间距、圆角、触控尺寸收敛成常量，
 * 新写的界面直接用，老界面逐步替换。
 */
object JoyReadDimens {

    // 间距（4 的倍数）
    val spaceXxs = 2.dp
    val spaceXs = 4.dp
    val spaceSm = 8.dp
    val spaceMd = 12.dp
    val spaceLg = 16.dp
    val spaceXl = 24.dp
    val spaceXxl = 32.dp

    // 圆角
    val radiusSm = 10.dp
    val radiusMd = 16.dp
    val radiusLg = 22.dp
    val radiusXl = 26.dp
    val radiusPill = 999.dp

    // 描边与阴影尺度
    val borderHairline = 0.75.dp
    val cardElevation = 1.5.dp

    // 常用形状
    val shapeCard = RoundedCornerShape(radiusLg)
    val shapeTile = RoundedCornerShape(radiusMd)
    val shapeDialog = RoundedCornerShape(radiusXl)
    val shapeChip = RoundedCornerShape(radiusPill)

    /** 最小可点击区域（Material 建议 48dp，无障碍硬性要求）。 */
    val touchTarget = 48.dp

    /** 阅读区左右留白，保证长文行长在 30–40 字之间。 */
    val readerHorizontalPadding = 22.dp

    /** 底部工具栏高度（配合沉浸模式做偏移）。 */
    val bottomBarHeight = 64.dp
}
