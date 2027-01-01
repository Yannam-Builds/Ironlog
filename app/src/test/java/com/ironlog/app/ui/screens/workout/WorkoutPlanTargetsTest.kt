package com.ironlog.app.ui.screens.workout

import com.ironlog.app.domain.training.RepTarget
import com.ironlog.app.ui.state.*
import org.junit.Assert.*
import org.junit.Test

class WorkoutPlanTargetsTest {
    @Test fun `save added exercises uses each row target range and leaves actual reps alone`() {
        val state=WorkoutState(
            addedExercises=listOf(AddedExerciseEntry("bench","Bench"),AddedExerciseEntry("bench","Bench")),
            targetOverrides=mapOf(2 to TargetOverride(4,8,RepTarget(8,12)),3 to TargetOverride(2,5,RepTarget(5,7))),
            setLog=mapOf(2 to listOf(LoggedSet(weight=50.0,reps=10.0))),
        )
        val inputs=buildAddedExercisePlanInputs(state,2)
        assertEquals(listOf("8-12","5-7"),inputs.map { it.reps })
        assertEquals(listOf(4,2),inputs.map { it.sets })
        assertEquals(10.0,state.setLog[2]!!.single().reps,0.0)
    }
    @Test fun `fixed legacy and duration targets remain separate`() {
        val state=WorkoutState(addedExercises=listOf(AddedExerciseEntry("run","Run",trackingType="duration",reps=60)),
            targetOverrides=mapOf(0 to TargetOverride(1,90,RepTarget(8,12))))
        assertEquals("90",buildAddedExercisePlanInputs(state,0).single().reps)
        assertEquals("8",buildAddedExercisePlanInputs(WorkoutState(addedExercises=listOf(AddedExerciseEntry("bench","Bench"))),0).single().reps)
    }
}
