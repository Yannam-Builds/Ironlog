package com.ironlog.app.ui.screens.home

import com.ironlog.app.domain.intelligence.WorkoutSuggestionEngine
import com.ironlog.app.ui.model.UiPlanDay
import com.ironlog.app.ui.model.UiPlanExercise
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeWorkoutHeadingTest {
    private val days = listOf(UiPlanDay("push", "Push"), UiPlanDay("pull", "Pull"))

    @Test fun recommendationNamesTheDayRatherThanTheLongProgram() {
        assertEquals("Pull", homeWorkoutHeading(null, null, days, "pull"))
        assertEquals("Push", homeWorkoutHeading(null, null, days, null))
    }

    @Test fun activeIdentityTakesPriorityEvenWithoutAName() {
        assertEquals("Workout in progress", homeWorkoutHeading("active", "", days, "pull"))
        assertEquals("Freestyle", homeWorkoutHeading("active", "Freestyle", days, "pull"))
    }

    @Test fun emptyPlanStillOffersARealStrengthSession() {
        assertEquals("Your strength session", homeWorkoutHeading(null, null, emptyList(), null))
    }

    @Test fun multiDayRecommendationWaitsForRecoveryIncludingLegFatigue() {
        val squat = UiPlanDay("legs", "Squat", exercises = listOf(UiPlanExercise("squat", "squat", "Squat", 3, "8", 90)))
        val bench = UiPlanDay("push", "Bench", exercises = listOf(UiPlanExercise("bench", "bench", "Bench Press", 3, "8", 90)))
        val plan = listOf(squat, bench)
        val engine = WorkoutSuggestionEngine()

        assertNull(homePlanDaysByRecovery(plan, null, engine))
        assertEquals("Your strength session", homeWorkoutHeading(null, null, plan, null, recommendationPending = true))
        assertEquals(listOf(bench, squat), homePlanDaysByRecovery(plan, mapOf("Legs" to 0.2), engine))
        assertEquals(plan, homePlanDaysByRecovery(plan, emptyMap(), engine))
        assertEquals(listOf(squat), homePlanDaysByRecovery(listOf(squat), null, engine))
    }
}
