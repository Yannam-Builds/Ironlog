package com.ironlog.app.domain.ai

import com.ironlog.app.util.ExerciseTrackingTypeNormalizer
import org.junit.Assert.assertEquals
import org.junit.Test

class AiPlanPromptGuidanceTest {
    @Test fun everyAdvertisedTrackingTypeIsCanonicalAndRetainsItsMeaning() {
        val options = AI_PLAN_TRACKING_TYPE_OPTIONS.split(" | ")
        assertEquals(listOf("weight_reps", "duration", "duration_distance", "duration_weight"), options)
        options.forEach { tracking ->
            assertEquals(tracking, ExerciseTrackingTypeNormalizer.normalize(
                name = "Custom Movement", category = "strength", equipment = "Other",
                explicitTrackingType = tracking))
        }
    }
}
