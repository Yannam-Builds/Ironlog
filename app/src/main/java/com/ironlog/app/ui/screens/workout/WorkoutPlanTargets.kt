package com.ironlog.app.ui.screens.workout

import com.ironlog.app.data.model.PlanExerciseInput
import com.ironlog.app.domain.training.RepTarget
import com.ironlog.app.ui.state.WorkoutState

/** Save the athlete's prescribed target, independently of the numeric repetitions they logged. */
internal fun buildAddedExercisePlanInputs(state: WorkoutState, baseExerciseCount: Int): List<PlanExerciseInput> =
    state.addedExercises.mapIndexed { addedIndex, entry ->
        val target = state.targetOverrides[baseExerciseCount + addedIndex]
        val range = target?.range?.takeIf { RepTarget.forTracking(it.toString(), entry.trackingType) != null }
        PlanExerciseInput(
            exerciseId = entry.exerciseId,
            sets = target?.sets ?: entry.sets,
            reps = range?.toString() ?: (target?.reps ?: entry.reps).toString(),
        )
    }
