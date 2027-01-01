package com.ironlog.app.navigation

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ironlog.app.ui.context.useTheme
import com.ironlog.app.ui.components.rememberWorkoutMotionAllowed
import com.ironlog.app.ui.theme.LocalLiquidGlassEnabled
import com.ironlog.app.ui.theme.Text
import dev.chrisbanes.haze.HazeState

// Drawing-only upgrade: layout constants and icon/label styles match the original bar.
@Composable
internal fun IronLogTabBar(
    selectedIndex: Int,
    onTabSelected: (Int) -> Unit,
    hazeState: HazeState,
    modifier: Modifier = Modifier,
    graphicsEnabled: Boolean = true,
    compact: Boolean = false,
) {
    val colors   = useTheme()
    val glassEnabled = LocalLiquidGlassEnabled.current && graphicsEnabled
    val interactions = remember { List(TabScreens.size) { MutableInteractionSource() } }
    val tabPressed = interactions.map { it.collectIsPressedAsState().value }
    val pressed = tabPressed.any { it }
    val press by animateFloatAsState(if (pressed) 1f else 0f, tween(140), label = "glass_press")
    val tabCount = TabScreens.size
    val barHeight = 64.dp
    val animateCompaction = rememberWorkoutMotionAllowed(graphicsEnabled)
    val animatedCompact by animateFloatAsState(
        targetValue = if (compact) 1f else 0f,
        animationSpec = if (animateCompaction) tween(260, easing = FastOutSlowInEasing) else snap(),
        label = "tab_bar_compaction",
    )
    val compaction = if (animateCompaction) animatedCompact else if (compact) 1f else 0f

    // Animated slide: 0f = first tab, (tabCount-1).toFloat() = last tab.
    // Spring is slightly underdamped so it overshoots and bounces back — the
    // liquid-glass feel the user asked for.
    val pillOffset by animateFloatAsState(
        targetValue  = selectedIndex.toFloat(),
        animationSpec = spring(stiffness = 400f, dampingRatio = 0.82f), // subtle glide, no bounce
        label        = "pill_slide",
    )

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(barHeight),
        contentAlignment = Alignment.BottomCenter,
    ) {
        val compactWidth = (maxWidth * 0.84f).coerceIn(minOf(maxWidth, 48.dp * tabCount), maxWidth)
        val visualWidth = maxWidth - (maxWidth - compactWidth) * compaction
        val visualHeight = barHeight - 16.dp * compaction
        TabBarBackground(
            hazeState, colors, pillOffset, selectedIndex, tabCount, press, glassEnabled,
            visualWidth, visualHeight,
        )

        // Keep a 64dp touch row while the pill and its contents shrink within it.
        Row(Modifier.width(visualWidth).fillMaxHeight()) {
            TabScreens.forEachIndexed { index, tab ->
                val selected = index == selectedIndex

                // Independent tint spring — settles a touch later than the pill
                // so the colour shift trails the glass, mimicking a light-leak.
                val tintFraction by animateFloatAsState(
                    targetValue  = if (selected) 1f else 0f,
                    animationSpec = spring(stiffness = 360f, dampingRatio = 0.80f),
                    label        = "tint_$index",
                )
                val tint = if (glassEnabled || colors.tabBg.luminance() > .5f) liquidGlassTabInk(colors, tintFraction)
                    else lerp(colors.muted, colors.accent, tintFraction)

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .testTag("nav-tab-$index")
                        .selectable(
                            selected = selected,
                            role = Role.Tab,
                            interactionSource = interactions[index],
                            indication = null,
                            onClick = { onTabSelected(index) },
                        ),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Column(
                        Modifier.height(visualHeight),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(1.dp * (1f - compaction), Alignment.CenterVertically),
                    ) {
                    Icon(
                        imageVector        = tab.icon,
                        contentDescription = tab.name,
                        tint               = tint,
                        modifier           = Modifier.size(21.dp - 3.dp * compaction),
                    )
                    if (compaction < 1f) Text(
                        text          = tab.name,
                        color         = tint,
                        fontSize      = 12.sp,
                        lineHeight    = 12.sp,  // readable metadata while preserving the 64dp bar geometry
                        fontWeight    = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines      = 1,
                        letterSpacing = 0.1.sp,
                        modifier = Modifier
                            .clipToBounds()
                            .graphicsLayer { alpha = ((1f - compaction) * 1.5f - .5f).coerceIn(0f, 1f) }
                            .layout { measurable, constraints ->
                                val label = measurable.measure(constraints)
                                val visibleHeight = (label.height * (1f - compaction)).toInt()
                                layout(label.width, visibleHeight) { label.placeRelative(0, 0) }
                            },
                    )
                    }
                }
            }
        }
    }
}

@Composable
private fun TabBarBackground(
    hazeState: HazeState,
    colors: com.ironlog.app.ui.theme.IronLogThemeTokens,
    pillOffset: Float,
    selectedIndex: Int,
    tabCount: Int,
    press: Float,
    glassEnabled: Boolean,
    width: androidx.compose.ui.unit.Dp,
    height: androidx.compose.ui.unit.Dp,
) {
    val shape = RoundedCornerShape(999.dp)
    Box(Modifier.size(width, height).clip(shape).background(if (glassEnabled) Color.Transparent else colors.tabBg)) {
        if (glassEnabled) {
            LiquidGlassBackground(hazeState, colors, pillOffset, selectedIndex, tabCount, press)
        } else {
            val tabWidth = width / tabCount
            val pad = 5.dp
            val (top, bottom) = solidTabPillTints(colors)
            Box(
                Modifier.absoluteOffset(x = tabWidth * pillOffset + pad, y = pad)
                    .size((tabWidth - pad * 2).coerceAtLeast(0.dp), height - pad * 2)
                    .clip(shape)
                    .background(Brush.verticalGradient(listOf(top, bottom))),
            )
        }
    }
}

internal fun solidTabPillTints(colors: com.ironlog.app.ui.theme.IronLogThemeTokens): Pair<Color, Color> =
    if (colors.tabBg.luminance() > .5f) colors.accent.copy(alpha = .14f) to Color.Black.copy(alpha = .08f)
    else Color.White.copy(alpha = .30f) to Color.White.copy(alpha = .10f)

/** Unknown imported values retain balanced rendering without rewriting their stored value. */
internal fun navigationGraphicsEnabled(performanceMode: String?): Boolean = performanceMode != "battery"
