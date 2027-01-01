package com.ironlog.app.ui.screens.home

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeWeightTrendTest {
    @Test fun `both gaining and losing are favorable when they close the goal distance`() {
        assertEquals(HomeWeightTrend.TOWARD_GOAL, homeWeightTrend(79.0, -1.0, 75.0))
        assertEquals(HomeWeightTrend.TOWARD_GOAL, homeWeightTrend(71.0, 1.0, 75.0))
        assertEquals(HomeWeightTrend.AWAY_FROM_GOAL, homeWeightTrend(81.0, 1.0, 75.0))
        assertEquals(HomeWeightTrend.AWAY_FROM_GOAL, homeWeightTrend(69.0, -1.0, 75.0))
    }

    @Test fun `overshoot compares remaining distance instead of the sign of weight change`() {
        assertEquals(HomeWeightTrend.TOWARD_GOAL, homeWeightTrend(76.0, 3.0, 75.0))
        assertEquals(HomeWeightTrend.AWAY_FROM_GOAL, homeWeightTrend(78.0, 4.0, 75.0))
        assertEquals(HomeWeightTrend.NEUTRAL, homeWeightTrend(76.0, 2.0, 75.0))
        assertEquals(HomeWeightTrend.TOWARD_GOAL, homeWeightTrend(75.0, -1.0, 75.0))
    }

    @Test fun `missing invalid unchanged or nonpositive measurements stay neutral`() {
        listOf(null, Double.NaN, Double.POSITIVE_INFINITY, 0.0, -1.0).forEach {
            assertEquals(HomeWeightTrend.NEUTRAL, homeWeightTrend(75.0, 1.0, it))
            assertEquals(HomeWeightTrend.NEUTRAL, homeWeightTrend(it, 1.0, 75.0))
        }
        assertEquals(HomeWeightTrend.NEUTRAL, homeWeightTrend(75.0, null, 74.0))
        assertEquals(HomeWeightTrend.NEUTRAL, homeWeightTrend(75.0, Double.NaN, 74.0))
        assertEquals(HomeWeightTrend.NEUTRAL, homeWeightTrend(75.0, 0.0, 74.0))
        assertEquals(HomeWeightTrend.NEUTRAL, homeWeightTrend(75.0, 76.0, 74.0))
    }
}
