package com.ironlog.app.ui.screens.stats

import com.ironlog.app.util.formatVolumeFromKg
import kotlin.math.abs

internal fun formatHistoryVolumeDelta(deltaKg: Double, weightUnit: String): String {
    val sign = if (deltaKg >= 0) "+" else "-"
    return "$sign${formatVolumeFromKg(abs(deltaKg), weightUnit)} vs prev"
}
