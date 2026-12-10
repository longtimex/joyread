package com.joyread.android.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 按当前窗口宽度划分的三档（与 Material 3 Window Size Class 的断点一致）。 */
enum class JoyReadWidthClass { COMPACT, MEDIUM, EXPANDED }

/**
 * 屏幕自适应规则。
 *
 * 之前所有页面都按手机竖屏写死：平板 / 横屏 / 折叠屏展开时内容被拉满整个宽度，
 * 卡片、按钮被拉得很长，书架网格永远两列。
 * 这里统一给出：内容最大宽度、弹窗最大宽度、阅读区最大宽度、书架网格列数和阅读区左右留白。
 * 宽度取自 LocalConfiguration.screenWidthDp，分屏 / 小窗模式下反映的是当前窗口而不是整块屏幕。
 */
object JoyReadAdaptive {

    /** 主界面（书架 / 复习 / 共读 / 我的）内容区最大宽度，超出部分居中留白。 */
    val contentMaxWidth: Dp = 840.dp

    /** 阅读正文最大宽度，保证宽屏下单行长度仍然适合阅读。 */
    val readerMaxWidth: Dp = 720.dp

    /** 自定义宽度弹窗的最大宽度。 */
    val dialogMaxWidth: Dp = 560.dp

    @Composable
    @ReadOnlyComposable
    fun widthClass(): JoyReadWidthClass {
        val widthDp = LocalConfiguration.current.screenWidthDp
        return when {
            widthDp < 600 -> JoyReadWidthClass.COMPACT
            widthDp < 840 -> JoyReadWidthClass.MEDIUM
            else -> JoyReadWidthClass.EXPANDED
        }
    }

    /** 书架网格列数：手机 2 列，大屏手机横屏 / 小平板 3 列，平板 4 列。 */
    @Composable
    @ReadOnlyComposable
    fun shelfGridColumns(): Int = when (widthClass()) {
        JoyReadWidthClass.COMPACT -> 2
        JoyReadWidthClass.MEDIUM -> 3
        JoyReadWidthClass.EXPANDED -> 4
    }

    /** 阅读区左右留白：小屏手机收窄，平板放宽。 */
    @Composable
    @ReadOnlyComposable
    fun readerHorizontalPadding(): Dp {
        val widthDp = LocalConfiguration.current.screenWidthDp
        return when {
            widthDp < 360 -> 16.dp
            widthDp < 600 -> 24.dp
            else -> 32.dp
        }
    }
}
