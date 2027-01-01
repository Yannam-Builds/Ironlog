package com.ironlog.app.ui.screens.home

import kotlin.math.abs

internal enum class HomeWeightTrend { TOWARD_GOAL, AWAY_FROM_GOAL, NEUTRAL }

/** Compare distance to the saved goal, including changes that cross the goal. Values are kg. */
internal fun homeWeightTrend(currentKg: Double?, deltaKg: Double?, goalKg: Double?): HomeWeightTrend {
    val current = currentKg?.takeIf { it.isFinite() && it > 0.0 } ?: return HomeWeightTrend.NEUTRAL
    val delta = deltaKg?.takeIf(Double::isFinite) ?: return HomeWeightTrend.NEUTRAL
    val goal = goalKg?.takeIf { it.isFinite() && it > 0.0 } ?: return HomeWeightTrend.NEUTRAL
    val previous = (current - delta).takeIf { it.isFinite() && it > 0.0 } ?: return HomeWeightTrend.NEUTRAL
    val improvement = abs(previous - goal) - abs(current - goal)
    return when {
        improvement > 0.000001 -> HomeWeightTrend.TOWARD_GOAL
        improvement < -0.000001 -> HomeWeightTrend.AWAY_FROM_GOAL
        else -> HomeWeightTrend.NEUTRAL
    }
}
