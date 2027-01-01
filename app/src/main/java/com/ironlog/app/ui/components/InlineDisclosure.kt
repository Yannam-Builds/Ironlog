package com.ironlog.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Short state transitions use Compose's system motion-duration scale, including disabled animations. */
@Composable
internal fun InlineDisclosure(
    expanded: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable AnimatedVisibilityScope.() -> Unit,
) {
    AnimatedVisibility(
        visible = expanded,
        modifier = modifier,
        enter = fadeIn(tween(180)) + expandVertically(tween(180, easing = LinearOutSlowInEasing)),
        exit = fadeOut(tween(120)) + shrinkVertically(tween(180, easing = LinearOutSlowInEasing)),
        content = content,
    )
}
