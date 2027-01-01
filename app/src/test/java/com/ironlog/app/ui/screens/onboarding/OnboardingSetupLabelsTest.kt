package com.ironlog.app.ui.screens.onboarding

import com.ironlog.app.data.seed.PROGRAM_TEMPLATES
import com.ironlog.app.domain.intelligence.INTELLIGENCE_MODE_CLOUD_AI
import com.ironlog.app.domain.intelligence.ProgramRecommendationEngine
import com.ironlog.app.domain.intelligence.ProgramRecommendationProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingSetupLabelsTest {

    @Test
    fun `day list reads in week order and never empty`() {
        assertEquals("Mon, Wed, Fri", onboardingDayList(setOf(4, 0, 2)))
        assertEquals("No days", onboardingDayList(emptySet()))
        assertEquals("1 day a week", onboardingWeeklyTargetLabel(setOf(6)))
        assertEquals("3 days a week", onboardingWeeklyTargetLabel(setOf(0, 2, 4)))
    }

    @Test
    fun `quick start describes the defaults it will save`() {
        assertEquals(
            "Athlete · Strength · Mon, Wed, Fri · kg · on-device coaching",
            quickStartSummary(OnboardingDraft()),
        )
    }

    @Test
    fun `quick start follows the draft after going back to welcome`() {
        val changed = OnboardingDraft(
            userName = " Pranav ",
            goalMode = "HYPERTROPHY",
            selectedDayIndices = setOf(1, 3),
            weightUnit = "lbs",
            intelligenceMode = INTELLIGENCE_MODE_CLOUD_AI,
        )
        assertEquals("Pranav · Muscle growth · Tue, Thu · lbs · cloud coaching", quickStartSummary(changed))
    }

    @Test
    fun `review labels use the same words as the option cards`() {
        assertEquals("General fitness", onboardingGoalLabel("GENERAL_FITNESS"))
        assertEquals("Conservative", onboardingProgressionLabel("LINEAR"))
        assertEquals("Balanced", onboardingProgressionLabel("DOUBLE_PROGRESSION"))
    }

    @Test
    fun `starter plan details drop facts every option shares`() {
        val ranked = ProgramRecommendationEngine.rank(
            PROGRAM_TEMPLATES,
            ProgramRecommendationProfile(goalMode = "STRENGTH", weeklyDays = 3),
        ).take(4)
        val details = starterPlanDetails(ranked)

        assertEquals(ranked.size, details.size)
        val sameDays = ranked.map { it.template.days.size }.distinct().size == 1
        val sameExperience = ranked.map { it.experienceLabel }.distinct().size == 1
        ranked.forEach { recommendation ->
            val line = details.getValue(recommendation.template.id)
            assertTrue(line, line.contains("per session"))
            assertTrue(line, line.contains(recommendation.sessionLengthLabel))
            if (sameDays) assertFalse(line, line.contains("${recommendation.template.days.size} days"))
            if (sameExperience) assertFalse(line, line.contains(recommendation.experienceLabel))
        }
    }
}
