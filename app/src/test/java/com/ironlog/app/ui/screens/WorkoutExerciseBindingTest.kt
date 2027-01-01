package com.ironlog.app.ui.screens.workout

import org.junit.Assert.assertEquals
import org.junit.Test
import com.ironlog.app.ui.state.*
import com.ironlog.app.data.model.LegacyExerciseShape

class WorkoutExerciseBindingTest {
    @Test fun swapAddedRowClearsIncompatibleDraftAndPreservesNeighborsAndNewPlanIdentity() {
        val old = WorkoutInput("60", "8")
        val before = WorkoutState(
            addedExercises = listOf(AddedExerciseEntry("bench", "Bench")),
            inputs = mapOf(0 to old, 1 to old),
            restTimer = RestTimerState(active = true, paused = true, pausedRemainingMs = 74000, triggerExIndex = 1),
            ghostData = mapOf(1 to GhostData(sets = listOf(GhostSet(60.0, 8.0)))),
            pendingWarmups = mapOf(1 to listOf(PendingWarmup(weightKg = 20.0, reps = 5))),
            targetOverrides = mapOf(1 to TargetOverride(4, 6)),
            supersetGroups = mapOf(1 to "A"),
        )
        val plank = LegacyExerciseShape("", "plank", "Plank", emptyList(), null, emptyList(),
            "Bodyweight", "strength", "duration", false, emptyList(), true, null, null, null, null, emptyList(), "")
        val after = workoutReducer(before, WorkoutAction.SwapExercise(1, plank, 1))
        assertEquals(mapOf(0 to old), after.inputs)
        assertEquals(before.restTimer.copy(triggerExIndex = null), after.restTimer)
        assertEquals(0, after.ghostData.size + after.pendingWarmups.size + after.targetOverrides.size)
        assertEquals("A", after.supersetGroups[1])
        assertEquals("duration", after.addedExercises.single().trackingType)
        assertEquals("plank", buildAddedExercisePlanInputs(after, 1).single().exerciseId)
    }

    @Test fun reorderedDuplicatesKeepTheirOwnSetsAndFallbackCannotStealAnExactRow() {
        val rows = listOf(WorkoutExerciseBinding("a", "plank", 0), WorkoutExerciseBinding("b", "plank", 1))
        assertEquals(mapOf(1 to "a", 0 to "b"),
            buildWorkoutExerciseIndexMap(listOf("plank", "plank"), rows, listOf(1, 0)))
        assertEquals(mapOf(0 to "b", 1 to "a"), buildWorkoutExerciseIndexMap(listOf("legacy", "plank"), rows))
    }

    @Test
    fun mapsDuplicateExerciseIdsToDistinctWorkoutRowsInUiOrder() {
        val rows = listOf(
            WorkoutExerciseBinding(workoutExerciseId = "warmup-row", exerciseId = "bench", orderIndex = 0),
            WorkoutExerciseBinding(workoutExerciseId = "working-row", exerciseId = "bench", orderIndex = 1),
            WorkoutExerciseBinding(workoutExerciseId = "curl-row", exerciseId = "curl", orderIndex = 2),
        )

        val result = buildWorkoutExerciseIndexMap(
            exerciseIdsInUiOrder = listOf("bench", "bench", "curl"),
            workoutExerciseRows = rows,
        )

        assertEquals("warmup-row", result[0])
        assertEquals("working-row", result[1])
        assertEquals("curl-row", result[2])
    }
}
