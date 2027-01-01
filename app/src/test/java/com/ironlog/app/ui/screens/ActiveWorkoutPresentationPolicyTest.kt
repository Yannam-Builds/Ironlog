package com.ironlog.app.ui.screens

import com.ironlog.app.ui.screens.workout.*
import com.ironlog.app.ui.state.*
import org.junit.Assert.*
import org.junit.Test

class ActiveWorkoutPresentationPolicyTest {
    @Test fun volumeEquivalenceUsesActualMassAndNeverCreditsEmptySessions() {
        assertEquals("≈ 24 × 20 kg plates", plateVolumeComparison(480.0, "kg"))
        assertEquals("≈ 23.5 × 45 lb plates", plateVolumeComparison(480.0, "lbs"))
        for (kg in listOf(-1.0, 0.0, 1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertNull(plateVolumeComparison(kg, "kg"))
        }
    }

    @Test fun missingPlatesNeverClaimThatTheTargetCanBeLoaded() {
        val empty = com.ironlog.app.ui.screens.settings.GymProfileDto("id", "Test", 20.0)
        assertEquals("Bar only", getPlateText(20.0, 20.0, empty))
        assertEquals("Target unavailable · closest lower load 20 kg", getPlateText(80.0, 20.0, empty))
    }

    @Test fun pausedRestStaysVisibleWithoutDeadline() {
        assertTrue(showRestControls(RestTimerState(active = true, paused = true, pausedRemainingMs = 45000)))
        assertFalse(showRestControls(RestTimerState(active = true)))
        assertFalse(showRestControls(RestTimerState(paused = true)))
    }

    @Test fun reorderUsesExerciseKeysRegardlessOfWarningHeaderItems() {
        assertEquals(listOf(2, 0, 1), reorderExerciseKeys(listOf(0, 1, 2), "squat::2", "press::0"))
        assertEquals(listOf(0, 1), reorderExerciseKeys(listOf(0, 1), "notification-warning", "press::0"))
        assertEquals(listOf(0, 1), reorderExerciseKeys(listOf(0, 1), "press::0", "pr-banner"))
    }

    @Test fun volumeComparesOnlyMatchedWorkingSetsAndExcludesTimedAndAssistanceLoads() {
        val current = mapOf(
            0 to listOf(LoggedSet(weight = 20.0, reps = 10.0, type = "warmup"), LoggedSet(weight = 100.0, reps = 8.0)),
            1 to listOf(LoggedSet(weight = 50.0, reps = 60.0, trackingType = "duration_weight")),
            2 to listOf(LoggedSet(weight = 40.0, reps = 10.0, trackingType = "assisted_bodyweight")),
        )
        val previous = mapOf(0 to GhostData(tracking = com.ironlog.app.domain.training.TrackingMode.LOAD_REPS, sets = listOf(GhostSet(90.0, 8.0), GhostSet(90.0, 8.0), GhostSet(90.0, 8.0))))
        val summary = activeVolumeSummary(current, previous)
        assertEquals(800.0, summary.totalKg, 0.0)
        assertEquals(800.0, summary.matchedCurrentKg, 0.0)
        assertEquals(720.0, summary.matchedPreviousKg, 0.0)
        assertEquals(1, summary.matchedSets)
    }

    @Test fun additionalCurrentSetsAreOutsideTheMatchedComparison() {
        val summary = activeVolumeSummary(mapOf(0 to listOf(LoggedSet(weight = 100.0, reps = 8.0), LoggedSet(weight = 100.0, reps = 8.0))),
            mapOf(0 to GhostData(tracking = com.ironlog.app.domain.training.TrackingMode.LOAD_REPS, sets = listOf(GhostSet(90.0, 8.0)))))
        assertEquals(1600.0, summary.totalKg, 0.0)
        assertEquals(800.0, summary.matchedCurrentKg, 0.0)
        assertEquals(720.0, summary.matchedPreviousKg, 0.0)
    }

    @Test fun labelsDistinguishDistanceAssistanceAndAddedWeight() {
        assertEquals("DISTANCE (KM)", workoutInputLabels("duration_distance", false, "lbs").load)
        assertEquals("SECONDS", workoutInputLabels("duration_weight", false, "lbs").quantity)
        assertEquals("ASSIST LBS", workoutInputLabels("assisted_bodyweight", true, "lbs").load)
        assertEquals("ADDED KG", workoutInputLabels("bodyweight_plus_weight_reps", true, "kg").load)
    }

    @Test fun unknownOrIncompatiblePreviousTrackingCannotBecomeAWeightComparison() {
        val sets = mapOf(0 to listOf(LoggedSet(weight = 100.0, reps = 8.0)))
        for (mode in listOf(com.ironlog.app.domain.training.TrackingMode.UNKNOWN, com.ironlog.app.domain.training.TrackingMode.DURATION)) {
            val summary = activeVolumeSummary(sets, mapOf(0 to GhostData(sets = listOf(GhostSet(100.0, 60.0)), tracking = mode)))
            assertEquals(800.0, summary.totalKg, 0.0)
            assertEquals(0, summary.matchedSets)
        }
    }

    @Test fun legacyAssistanceMetadataDoesNotCountAsExternalLoad() {
        val summary = activeVolumeSummary(mapOf(0 to listOf(LoggedSet(weight = 40.0, reps = 10.0))), emptyMap(),
            mapOf(0 to com.ironlog.app.ui.model.HistoryExercise(name = "Assisted Pull Up", trackingType = "weight_reps", isBodyweight = true)))
        assertEquals(0.0, summary.totalKg, 0.0)
    }
}
