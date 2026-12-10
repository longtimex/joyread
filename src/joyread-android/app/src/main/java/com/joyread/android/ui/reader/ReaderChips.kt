package com.joyread.android.ui.reader

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** 底部阅读操控坞单项（带平滑颜色过渡与轻柔选中胶囊背板）。 */
@Composable
internal fun ReaderDockItem(
    @DrawableRes iconRes: Int,
    label: String,
    active: Boolean,
    accentColor: Color,
    fgColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val tint by animateColorAsState(
        targetValue = if (active) accentColor else fgColor.copy(alpha = 0.78f),
        animationSpec = tween(180),
        label = "dockTint"
    )
    val pillBg by animateColorAsState(
        targetValue = if (active) accentColor.copy(alpha = 0.13f) else Color.Transparent,
        animationSpec = tween(180),
        label = "dockPillBg"
    )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(pillBg)
            .clickable { onClick() }
            .padding(horizontal = 4.dp, vertical = 6.dp)
    ) {
        Icon(
            painter = painterResource(id = iconRes),
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(19.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

/** 阅读器面板内切换胶囊（带平滑过渡色与精致描边）。 */
@Composable
internal fun ReaderToggleChip(
    label: String,
    active: Boolean,
    accentColor: Color,
    baseFg: Color,
    onClick: () -> Unit
) {
    val bgColor by animateColorAsState(
        targetValue = if (active) accentColor.copy(alpha = 0.16f) else baseFg.copy(alpha = 0.06f),
        animationSpec = tween(180),
        label = "chipBg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (active) accentColor else baseFg.copy(alpha = 0.18f),
        animationSpec = tween(180),
        label = "chipBorder"
    )
    val textColor by animateColorAsState(
        targetValue = if (active) accentColor else baseFg.copy(alpha = 0.88f),
        animationSpec = tween(180),
        label = "chipText"
    )
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = bgColor,
        border = BorderStroke(width = 1.dp, color = borderColor),
        modifier = Modifier
            .height(32.dp)
            .clip(RoundedCornerShape(999.dp))
            .clickable { onClick() }
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 11.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = textColor,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}
