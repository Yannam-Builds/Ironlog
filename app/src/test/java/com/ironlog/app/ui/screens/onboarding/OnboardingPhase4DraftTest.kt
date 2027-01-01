package com.ironlog.app.ui.screens.onboarding

import com.ironlog.app.domain.gamification.BaselineCalibrationEngine
import org.junit.Assert.*
import org.junit.Test

class OnboardingPhase4DraftTest {
    @Test fun untouchedNormalFlowClaimsNoTrainingHistoryOrBodyweight() {
        val draft = OnboardingViewModel().draft.value
        val result = BaselineCalibrationEngine().calculate(onboardingCalibrationFromDraft(draft))
        assertEquals(0, draft.bodyweightKg)
        assertEquals(0, draft.trainingAgeMonths)
        assertEquals(0L, result.xp)
        assertTrue(result.supportedBadgeIds.isEmpty())
    }

    @Test fun reclassificationPreservesAnExplicitGoal() {
        val vm = OnboardingViewModel()
        vm.setClassification("LINEAR", "STRENGTH")
        vm.setGoalMode("HYPERTROPHY")
        vm.setClassification("UNDULATING", "GENERAL_FITNESS")
        assertEquals("UNDULATING", vm.draft.value.progressionStyle)
        assertEquals("HYPERTROPHY", vm.draft.value.goalMode)
    }

    @Test fun confirmedSelfReportStillSeedsTheIntentionalReducedTrustBaseline() {
        val vm = OnboardingViewModel()
        vm.updateBodyweightKg(70)
        vm.updateTrainingAgeMonths(19)
        vm.updateHistoricalTrainingDaysPerWeek(4)
        val result = BaselineCalibrationEngine().calculate(onboardingCalibrationFromDraft(vm.draft.value))
        assertEquals(6600L, result.xp)
        assertEquals(0.5, result.trustScore, 0.0)
    }
}
