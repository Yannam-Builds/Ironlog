package com.ironlog.app.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/** Choose the more legible system ink, including mid-tone dynamic Monet backgrounds. */
internal fun preferDarkSystemBarIcons(background: Color): Boolean {
    val luminance = background.luminance()
    return (luminance + .05f) / .05f >= 1.05f / (luminance + .05f)
}

private fun Context.windowActivity(): Activity? {
    var current = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        val base = current.baseContext
        if (base === current) return null
        current = base
    }
    return current as? Activity
}

/** Changes icon contrast only; bar visibility, transparency and layout insets stay owned by the activity. */
@Composable
internal fun SynchronizeSystemBarAppearance(background: Color) {
    val view = LocalView.current
    val darkIcons = preferDarkSystemBarIcons(background)
    SideEffect {
        if (view.isInEditMode) return@SideEffect
        val activity = view.context.windowActivity() ?: return@SideEffect
        WindowCompat.getInsetsController(activity.window, view).apply {
            isAppearanceLightStatusBars = darkIcons
            isAppearanceLightNavigationBars = darkIcons
        }
    }
}
