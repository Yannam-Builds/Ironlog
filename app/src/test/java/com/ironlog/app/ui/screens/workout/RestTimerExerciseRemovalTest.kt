package com.ironlog.app.ui.screens.workout

import com.ironlog.app.ui.state.*
import org.junit.Assert.*
import org.junit.Test

class RestTimerExerciseRemovalTest {
    private val timer = RestTimerState(active = true, endTime = 123000, endElapsedTime = 90000,
        bootCount = 4, total = 90, paused = false, triggerExIndex = 1)
    private fun removed(index: Int) = workoutReducer(WorkoutState(restTimer = timer),
        WorkoutAction.RemoveExercise(index, baseExercisesCount = 3, removedBaseIndex = index)).restTimer
    @Test fun deletingLatestSetDetachesPausedRestWhileDeletingAnotherSetDoesNot() {
        val paused = timer.copy(paused = true, pausedRemainingMs = 74000)
        val state = WorkoutState(restTimer = paused, setLog = mapOf(1 to listOf(LoggedSet(), LoggedSet(type = "warmup"))))
        assertEquals(paused, workoutReducer(state, WorkoutAction.DeleteSet(1, 0)).restTimer)
        assertEquals(paused.copy(triggerExIndex = null), workoutReducer(state, WorkoutAction.DeleteSet(1, 1)).restTimer)
    }

    @Test fun removingEarlierExerciseReindexesTriggerWithoutChangingCountdown() {
        assertEquals(timer.copy(triggerExIndex = 0), removed(0))
    }
    @Test fun removingTriggeringExerciseClearsContextWithoutChangingCountdown() {
        assertEquals(timer.copy(triggerExIndex = null), removed(1))
    }
    @Test fun removingLaterExerciseKeepsTheOriginalTimer() { assertEquals(timer, removed(2)) }
}
